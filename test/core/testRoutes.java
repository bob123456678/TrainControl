package core;

import java.util.LinkedList;
import java.util.Collections;
import java.util.concurrent.Callable;
import static support.Fixtures.underTurkish;
import org.traincontrol.base.RouteCommand;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_ACCESSORY;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_FUNCTION;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_LOCOMOTIVE;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_STOP;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_AUTONOMY_LIGHTS_ON;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_FUNCTIONS_OFF;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_LIGHTS_ON;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_LOCOMOTIVE_DIRECTION;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_ROUTE;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import org.json.JSONArray;
import org.traincontrol.marklin.file.CS2File;
import org.traincontrol.marklin.MarklinControlStation;
import static org.traincontrol.marklin.MarklinControlStation.init;
import org.traincontrol.marklin.MarklinRoute;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.NodeExpression;
import org.traincontrol.base.Route;
import org.traincontrol.marklin.MarklinAccessory;
import static org.traincontrol.base.Accessory.accessoryDecoderType.DCC;
import static org.traincontrol.base.Accessory.accessoryDecoderType.MM2;
import org.traincontrol.base.Locomotive;
import static org.traincontrol.base.Locomotive.locDirection.DIR_BACKWARD;
import static org.traincontrol.base.Locomotive.locDirection.DIR_FORWARD;

/**
 *
 * @author adam
 */
public class testRoutes
{   
    public static MarklinControlStation model;
        
    private static final int MAX_NUM_COMMANDS = 10;

    /**
     * The seed every `Random` in this class is built from: one constant rather than a seed at each site, so a failing
     * run names its inputs and can be repeated whole by changing this line.
     */
    private static final long SEED = 20260905L;

    private static final Random RANDOM = new Random(SEED);
    
    public testRoutes()
    {
    }

    public static MarklinRoute generateRandomRoute()
    {
        // Generate random values for parameters
        Random random = new Random(RANDOM.nextLong());
        String name = "Route: " + random.nextInt(1000);
        int id = random.nextInt(1000);
        int s88 = random.nextInt(10000);
        boolean enabled = random.nextBoolean();
        
        MarklinAccessory.accessoryDecoderType[] protocols = new MarklinAccessory.accessoryDecoderType[]{MM2, DCC};

        // Randomly select s88Triggers value
        MarklinRoute.s88Triggers triggerType = (random.nextBoolean()) ? MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED : MarklinRoute.s88Triggers.OCCUPIED_THEN_CLEAR;

        List<RouteCommand> conditions = new ArrayList<>();
        
        for (int i = 0; i < random.nextInt(10); i++)
        {
            switch (random.nextInt(3))
            {
                case 0:
                    conditions.add(RouteCommand.RouteCommandFeedback(random.nextInt(100), random.nextBoolean()));
                    break;
                case 1:
                    conditions.add(RouteCommand.RouteCommandAccessory(random.nextInt(100), protocols[random.nextInt(2)], random.nextInt(2) == 1));
                    break;
                case 2:
                    conditions.add(RouteCommand.RouteCommandAutoLocomotive(model.getLocList().get(random.nextInt(model.getLocList().size())), random.nextInt(4000)));
                    break;
            }
        }
           
        List<RouteCommand> routeCommands = new ArrayList<>();

        // Populate the list with random RouteCommand objects
        for (int i = 0; i < random.nextInt(40); i++)
        {    
            RouteCommand.commandType[] types = new RouteCommand.commandType[]{TYPE_ACCESSORY, TYPE_STOP, TYPE_FUNCTION, TYPE_LOCOMOTIVE, TYPE_LOCOMOTIVE_DIRECTION,
                 TYPE_AUTONOMY_LIGHTS_ON, TYPE_FUNCTIONS_OFF, TYPE_LIGHTS_ON, TYPE_ROUTE
            };
            RouteCommand.commandType randomType = types[random.nextInt(types.length)];
            
            MarklinAccessory.accessoryDecoderType randomProtocol = protocols[random.nextInt(2)];
            
            switch (randomType)
            {
                case TYPE_AUTONOMY_LIGHTS_ON:
                    routeCommands.add(RouteCommand.RouteCommandAutonomyLightsOn());
                    break;
                    
                case TYPE_FUNCTIONS_OFF:
                    routeCommands.add(RouteCommand.RouteCommandFunctionsOff());
                    break;
                    
                case TYPE_LIGHTS_ON:
                    routeCommands.add(RouteCommand.RouteCommandLightsOn());
                    break;
                    
                case TYPE_ROUTE:
                    String selectedRoute = model.getRouteList().get(random.nextInt(model.getRouteList().size()));
                    String routeName = model.getRoute(selectedRoute).getName();
                    routeCommands.add(RouteCommand.RouteCommandRoute(routeName));
                    break;
                
                case TYPE_ACCESSORY:
                    int address = random.nextInt(100) + 1;
                    boolean setting = random.nextBoolean();
                    RouteCommand accessoryCommand = RouteCommand.RouteCommandAccessory(address, randomProtocol, setting);
                    
                    if (random.nextBoolean())
                    {
                        accessoryCommand.setDelay(random.nextInt(1000));
                    }
                    
                    routeCommands.add(accessoryCommand);                    
                    break;
                
                case TYPE_STOP:
                    RouteCommand stopCommand = RouteCommand.RouteCommandStop();
                    routeCommands.add(stopCommand);
                    break;
                    
                case TYPE_LOCOMOTIVE:
                    String locName = model.getLocList().get(random.nextInt(model.getLocList().size()));
                    int speed = random.nextInt(101);
                    
                    RouteCommand locCommand = RouteCommand.RouteCommandLocomotiveSpeed(locName, speed);
                    
                    if (random.nextBoolean())
                    {
                        locCommand.setDelay(random.nextInt(1000));
                    }
                    
                    routeCommands.add(locCommand);
                    break;
                    
                case TYPE_LOCOMOTIVE_DIRECTION:
                    String locNameForDirection = model.getLocList().get(random.nextInt(model.getLocList().size()));
                    int direction = random.nextInt(2);
                    
                    RouteCommand locCommandDirection = RouteCommand.RouteCommandLocomotiveDirection(locNameForDirection, direction == 0 ? DIR_FORWARD : DIR_BACKWARD);
                    
                    if (random.nextBoolean())
                    {
                        locCommandDirection.setDelay(random.nextInt(1000));
                    }
                    
                    routeCommands.add(locCommandDirection);
                    break;
                    
                case TYPE_FUNCTION:
                    String flocName = model.getLocList().get(random.nextInt(model.getLocList().size()));
                    boolean state = random.nextBoolean();
                    int function = random.nextInt(33);
                    
                    RouteCommand funcCommand = RouteCommand.RouteCommandFunction(flocName, function, state);
                    
                    if (random.nextBoolean())
                    {
                        funcCommand.setDelay(random.nextInt(1000));
                    }
                    
                    routeCommands.add(funcCommand);
                    break;
            }
        }

        // A ROUTE WITH AN EMERGENCY STOP HAS NO OTHER COMMANDS: a draw that put a stop among other commands keeps its
        // other commands, or now and then only its stops - the two kinds of route there are.
        if (MarklinRoute.mixesAStop(routeCommands))
        {
            if (random.nextInt(4) == 0) routeCommands.removeIf(command -> !command.isStop());
            else routeCommands.removeIf(RouteCommand::isStop);
        }

        for (int i = 0; i < random.nextInt(20); i++)
        {
            int address = random.nextInt(100);
            boolean setting = random.nextBoolean();
            
            MarklinAccessory.accessoryDecoderType randomProtocol = protocols[random.nextInt(2)];
            
            RouteCommand accessoryCommand = RouteCommand.RouteCommandAccessory(address, randomProtocol, setting);
            conditions.add(accessoryCommand);
        }
        
        MarklinRoute route = new MarklinRoute(model, name, id, routeCommands, s88, triggerType, enabled, NodeExpression.fromList(conditions));
        
        return route;
    }
    
    @Test
    public void testLocomotiveRenameInRouteCommand()
    {
        // Step 1: Get two locomotive names from the model
        List<String> locList = model.getLocList();
        assertTrue(locList.size() >= 2);

        String originalName = locList.get(0);
        String testName = originalName + "_test";
        String untouchedName = locList.get(1); // this one won't be renamed

        // Step 2: Create multiple locomotive commands
        int speed = 42;
        int functionNumber = 3;
        boolean functionSetting = true;
        int s88Address = 1234;
        Locomotive.locDirection direction = Locomotive.locDirection.DIR_FORWARD;

        int untouchedSpeed = 88;

        List<RouteCommand> routeCommands = new ArrayList<>();
        routeCommands.add(RouteCommand.RouteCommandLocomotiveSpeed(originalName, speed));
        routeCommands.add(RouteCommand.RouteCommandFunction(originalName, functionNumber, functionSetting));
        routeCommands.add(RouteCommand.RouteCommandAutoLocomotive(originalName, s88Address));
        routeCommands.add(RouteCommand.RouteCommandLocomotiveDirection(originalName, direction));

        // Add a command for the untouched locomotive
        routeCommands.add(RouteCommand.RouteCommandLocomotiveSpeed(untouchedName, untouchedSpeed));

        // Step 3: Create a route with these commands
        MarklinRoute route = new MarklinRoute(
            model,
            "TestRoute999",
            999,
            routeCommands,
            0,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            true,
            NodeExpression.fromList(new ArrayList<>())
        );

        model.newRoute(route);

        // Step 4: Rename the locomotive
        model.renameLoc(originalName, testName);

        // Step 5: Verify renamed commands reflect new name and retain values
        List<RouteCommand> renamedCommands = route.getRoute();

        assertEquals(testName, renamedCommands.get(0).getName());
        assertEquals(speed, renamedCommands.get(0).getSpeed());

        assertEquals(testName, renamedCommands.get(1).getName());
        assertEquals(functionNumber, renamedCommands.get(1).getFunction());
        assertEquals(functionSetting, renamedCommands.get(1).getSetting());

        assertEquals(testName, renamedCommands.get(2).getName());
        assertEquals(s88Address, renamedCommands.get(2).getAddress());

        assertEquals(testName, renamedCommands.get(3).getName());
        assertEquals(direction, renamedCommands.get(3).getDirection());

        // Verify untouched locomotive command remains unchanged
        assertEquals(untouchedName, renamedCommands.get(4).getName());
        assertEquals(untouchedSpeed, renamedCommands.get(4).getSpeed());

        // Step 6: Rename back to original name
        model.renameLoc(testName, originalName);

        // Step 7: Verify restored commands reflect original name and retain values
        List<RouteCommand> restoredCommands = route.getRoute();

        assertEquals(originalName, restoredCommands.get(0).getName());
        assertEquals(speed, restoredCommands.get(0).getSpeed());

        assertEquals(originalName, restoredCommands.get(1).getName());
        assertEquals(functionNumber, restoredCommands.get(1).getFunction());
        assertEquals(functionSetting, restoredCommands.get(1).getSetting());

        assertEquals(originalName, restoredCommands.get(2).getName());
        assertEquals(s88Address, restoredCommands.get(2).getAddress());

        assertEquals(originalName, restoredCommands.get(3).getName());
        assertEquals(direction, restoredCommands.get(3).getDirection());

        // Verify untouched locomotive command still remains unchanged
        assertEquals(untouchedName, restoredCommands.get(4).getName());
        assertEquals(untouchedSpeed, restoredCommands.get(4).getSpeed());

        model.deleteRoute(route.getName());
    }

    @Test
    public void testNodeExpressionEvaluation() throws Exception 
    {
        // Initialize model and set states.
        //
        // CREATED FIRST, AND ASSERTED: `setFeedbackState` returns false and does nothing for a module that is not in
        // the database; a missing one would fail much later with a message that says nothing about feedback 4.
        model.newFeedback(10, null);
        model.newFeedback(6, null);
        model.newFeedback(4, null);

        assertTrue(model.setFeedbackState("10", true), "feedback 10 is in the database");
        assertTrue(model.setFeedbackState("6", false), "feedback 6 is in the database");
        assertTrue(model.setFeedbackState("4", true), "feedback 4 is in the database");
        MarklinAccessory accessory1 = model.getAccessoryByAddress(60, MarklinAccessory.accessoryDecoderType.MM2);
        accessory1.setSwitched(true);
        MarklinAccessory accessory2 = model.getAccessoryByAddress(55, MarklinAccessory.accessoryDecoderType.MM2);
        accessory2.setSwitched(false);
        MarklinAccessory accessory3 = model.getAccessoryByAddress(50, MarklinAccessory.accessoryDecoderType.MM2);
        accessory3.setSwitched(true);
        MarklinAccessory accessory4 = model.getAccessoryByAddress(65, MarklinAccessory.accessoryDecoderType.MM2);
        accessory4.setSwitched(true);

        // Generate command strings
        String command1 = RouteCommand.RouteCommandAccessory(60, MM2, true).toLine(model.getAccessoryByAddress(60, MarklinAccessory.accessoryDecoderType.MM2));
        String command2 = RouteCommand.RouteCommandFeedback(10, true).toLine(null);
        String command3 = RouteCommand.RouteCommandFeedback(6, false).toLine(null);
        String command4 = RouteCommand.RouteCommandAccessory(55, MM2, false).toLine(model.getAccessoryByAddress(55, MarklinAccessory.accessoryDecoderType.MM2));
        String command5 = RouteCommand.RouteCommandFeedback(4, true).toLine(null);
        String command6 = RouteCommand.RouteCommandAccessory(50, MM2, true).toLine(model.getAccessoryByAddress(50, MarklinAccessory.accessoryDecoderType.MM2));
        String command7 = RouteCommand.RouteCommandAccessory(65, MM2, true).toLine(model.getAccessoryByAddress(65, MarklinAccessory.accessoryDecoderType.MM2));
        String commandOpposite1 = RouteCommand.RouteCommandAccessory(60, MM2, false).toLine(model.getAccessoryByAddress(60, MarklinAccessory.accessoryDecoderType.MM2));
        String commandOpposite2 = RouteCommand.RouteCommandFeedback(10, false).toLine(null); // False feedback
        String commandOpposite3 = RouteCommand.RouteCommandFeedback(6, true).toLine(null); // False feedback
        String commandOpposite4 = RouteCommand.RouteCommandAccessory(55, MM2, true).toLine(model.getAccessoryByAddress(55, MarklinAccessory.accessoryDecoderType.MM2));
        String commandOpposite6 = RouteCommand.RouteCommandAccessory(50, MM2, false).toLine(model.getAccessoryByAddress(50, MarklinAccessory.accessoryDecoderType.MM2));

        // Test 1: (Switch 60,turn Feedback 10,1) OR Feedback 10,0
        assertTrue(holds("(" + command1 + "\nAND\n" + command2 + ")\nOR\n" + commandOpposite2));

        // Test 2: (Switch 60,turn Feedback 10,1)
        assertTrue(holds("(" + command1 + "\nAND\n" + command2 + ")"));

        // Test 3: Switch 60,turn Feedback 6,0
        assertTrue(holds(command1 + "\nAND\n" + command3));

        // Test 4: Switch 60,turn OR (Feedback 6,0 Switch 55,straight)
        assertTrue(holds(command1 + "\nOR\n(" + command3 + "\nAND\n" + command4 + ")"));

        // Test 5: (Switch 60,turn Feedback 10,1 Feedback 6,0 Switch 55,straight) should be true
        assertTrue(holds("(" + command1 + " AND " + command2 + " AND " + command3 + " AND " + command4 + ")"));

        // Test 6: (Switch 60,turn) OR (Feedback 10,1 Switch 55,straight) should be true
        assertTrue(holds("(" + command1 + ")\nOR\n(" + command2 + "\nAND\n" + command4 + ")"));

        // Test 7: (Feedback 10,1 Switch 55,straight) OR (Feedback 6,0) should be true
        assertTrue(holds("(" + command2 + "\nAND\n" + command4 + ")\nOR\n(" + commandOpposite3 + ")"));

        // Test 7a: (Feedback 10,1 Switch 55,turn) OR (Feedback 6,0) should be false
        assertFalse(holds("(" + command2 + "\nAND\n" + commandOpposite4 + ")\nOR\n(" + commandOpposite3 + ")"));

        // Test 8: Feedback 10,1 (Feedback 6,0 OR Switch 55,straight) should be true
        assertTrue(holds(command2 + "\nAND \n(" + command3 + "\nOR\n" + command4 + ")"));

        // Test 8a: Feedback 10,0 (Feedback 6,1 OR Switch 55,turn) should be false
        assertFalse(holds(commandOpposite2 + " \n AND \n(" + commandOpposite3 + "\nOR\n" + commandOpposite4 + ")"));

        // Test 9: Switch 60,turn Switch 60,straight should be false
        assertFalse(holds(command1 + " AND " + commandOpposite1));

        // Test 10: (Feedback 10,1 Feedback 4,1) OR Switch 55,straight should be true
        assertTrue(holds("(" + command2 + " AND " + command5 + ")\nOR\n" + command4));

        // Test 11: (Feedback 10,1 Feedback 4,1) (Switch 60,straight) should be false
        assertFalse(holds("(" + command2 + " AND \n" + command5 + ") AND \n" + commandOpposite1));

        // Test 12: (Switch 50,turn) (Switch 55,straight) should be true
        assertTrue(holds("(" + command6 + ") AND \n" + command4));

        // Test 13: (Switch 50,turn) (Switch 50,straight) should be false
        assertFalse(holds("(" + command6 + ") AND \n" + commandOpposite6));

        // Test 14: Feedback 10,1 AND (Switch 50,turn OR Switch 55,straight) should be true
        assertTrue(holds(command2 + " AND \n(" + command6 + "\nOR\n" + command4 + ")"));

        // Test 15: Feedback 10,1 AND (Switch 50,straight OR Switch 55,turn) should be false
        assertFalse(holds(command2 + " AND \n(" + commandOpposite6 + "\nOR\n" + commandOpposite4 + ")"));

        // Test 16: (Switch 50,turn Feedback 4,1) AND (Switch 60,turn Feedback 10,1) should be true
        assertTrue(holds("(" + command6 + " AND \n" + command5 + ") AND \n(" + command1 + " AND \n" + command2 + ")"));

        // Test 17: (Switch 50,turn Feedback 4,0) AND (Switch 60,turn Feedback 10,1) should be false
        assertFalse(holds("(" + command6 + " AND \n" + commandOpposite3 + ") AND \n(" + command1 + " AND \n" + command2
            + ")"));

        // Test 18: (Switch 50,turn) AND (Switch 65,turn) should be true
        assertTrue(holds("(" + command6 + ") AND \n" + command7));
    }

    /**
     * A minimal autonomy configuration with a single station, so that autoloc conditions have a graph
     * to resolve against.
     */
    private static String stationOnlyAutonomy(String pointName, int s88)
    {
        return "{"
            + "\"points\": [ {\"name\": \"" + pointName + "\", \"station\": true, \"s88\": " + s88 + "} ],"
            + "\"edges\": [],"
            + "\"minDelay\": 0,"
            + "\"maxDelay\": 0,"
            + "\"defaultLocSpeed\": 30"
            + "}";
    }

    /**
     * Drives a sensor clear then occupied, holding each state well past
     * Locomotive.FEEDBACK_DURATION_THRESHOLD, then allows time for the route body to run.
     */
    private static void pulseFeedback(String feedbackName) throws InterruptedException
    {
        model.setFeedbackState(feedbackName, false);
        Thread.sleep(400);
        model.setFeedbackState(feedbackName, true);
        Thread.sleep(1500);
    }

    /**
     * An autoloc condition names a locomotive and the sensor it is expected to be at.  A locomotive
     * that is not on the autonomy graph at all simply does not satisfy that condition - it must
     * evaluate to false rather than failing.
     */
    @Test
    public void testAutoLocomotiveConditionWithUnplacedLocomotive() throws Exception
    {
        model.parseAuto(stationOnlyAutonomy("A4R_Unplaced", 8801));

        String locName = model.getLocList().get(0);

        assertNull(model.getAutoLayout().getLocomotiveLocation(model.getLocByName(locName)),
            "precondition: the locomotive is not on the graph");

        assertFalse(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(locName, 8801), model),
            "an unplaced locomotive cannot be at the named sensor");
    }

    /**
     * Control: placed at the named sensor, the same condition is satisfied.
     */
    @Test
    public void testAutoLocomotiveConditionWithPlacedLocomotive() throws Exception
    {
        model.parseAuto(stationOnlyAutonomy("A4R_Placed", 8802));

        String locName = model.getLocList().get(0);

        assertTrue(model.getAutoLayout().moveLocomotive(locName, "A4R_Placed", false),
            "precondition: the locomotive is placed at the station");

        assertTrue(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(locName, 8802), model),
            "a locomotive standing at the named sensor satisfies the condition");
    }

    /**
     * Control: placed somewhere else, the condition is not satisfied - and still does not fail.
     */
    @Test
    public void testAutoLocomotiveConditionAtADifferentSensor() throws Exception
    {
        model.parseAuto(stationOnlyAutonomy("A4R_Elsewhere", 8803));

        String locName = model.getLocList().get(0);

        assertTrue(model.getAutoLayout().moveLocomotive(locName, "A4R_Elsewhere", false));

        assertFalse(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(locName, 8804), model),
            "the locomotive is at 8803, not 8804");
    }

    /**
     * NOT AT is the same question turned around (FR-141): a train on no sensor is not at this one either, and a name
     * with no locomotive behind it satisfies neither form, so a typo cannot make a condition true.
     *
     * MUTATION: have `ViewListener.autoLocomotiveConditionHolds` ignore `isAtSensor` and the first assertion fails;
     * answer "not at" for a name with no locomotive and the last one does.
     */
    @Test
    public void testAutoLocomotiveConditionCanAskForATrainNotAtTheSensor() throws Exception
    {
        model.parseAuto(stationOnlyAutonomy("FR141_Station", 8805));

        String locName = model.getLocList().get(0);

        assertNull(model.getAutoLayout().getLocomotiveLocation(model.getLocByName(locName)),
            "precondition: the locomotive is not on the graph");

        assertTrue(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(locName, 8805, false), model),
            "a locomotive on no sensor was not said to be away from this one");

        assertTrue(model.getAutoLayout().moveLocomotive(locName, "FR141_Station", false),
            "precondition: the locomotive is placed at the station");

        assertFalse(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(locName, 8805, false), model),
            "a locomotive standing at the sensor was said not to be at it");

        assertTrue(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(locName, 8806, false), model),
            "a locomotive standing at 8805 was not said to be away from 8806");

        // The "at" form beside it, asked of the same train in the same place
        assertTrue(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(locName, 8805, true), model),
            "the at form no longer finds the locomotive at its own sensor");

        assertFalse(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(locName, 8806, true), model),
            "the at form finds the locomotive at a sensor it is not standing at");

        assertFalse(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive("FR-141 no such locomotive", 8806, false),
            model), "a name with no locomotive behind it satisfied a not-at condition");
    }

    /**
     * The operational consequence, end to end.
     *
     * executeAutoRoute evaluates a route's conditions inside a bare Thread with no exception handler.
     * If evaluating a condition fails, that thread dies and the route stops watching its sensor for the
     * rest of the session - while still reporting itself as enabled.  A condition that is merely not
     * satisfied must instead be retried on the next trigger.
     */
    @Test
    public void testUnsatisfiedAutoLocConditionDoesNotKillTheRouteMonitor() throws Exception
    {
        model.parseAuto(stationOnlyAutonomy("A4R_Monitor", 8811));

        model.newFeedback(8812, null);
        model.setFeedbackState("8812", false);

        MarklinAccessory observable = model.newSwitch(286, MM2, false);
        assertFalse(observable.isSwitched(), "precondition: the observed switch starts straight");

        String locName = model.getLocList().get(0);

        assertNull(model.getAutoLayout().getLocomotiveLocation(model.getLocByName(locName)),
            "precondition: the locomotive is not on the graph, so the condition is unsatisfied");

        List<RouteCommand> commands = new ArrayList<>();
        commands.add(RouteCommand.RouteCommandAccessory(286, MM2, true));

        List<RouteCommand> conditions = new ArrayList<>();
        conditions.add(RouteCommand.RouteCommandAutoLocomotive(locName, 8811));

        MarklinRoute route = new MarklinRoute(model, "A4 monitor survival route", 9801, commands, 8812,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, NodeExpression.fromList(conditions));

        try
        {
            // Let the monitor thread reach its blocking wait
            Thread.sleep(600);

            // First trigger: the condition is not satisfied, so the route must not fire
            pulseFeedback("8812");

            assertFalse(observable.isSwitched(),
                "the route must not fire while its condition is unsatisfied");

            // Now satisfy the condition
            assertTrue(model.getAutoLayout().moveLocomotive(locName, "A4R_Monitor", false));

            assertTrue(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(locName, 8811), model),
                "the condition is now satisfiable");

            assertTrue(route.isEnabled(), "the route still reports itself as enabled");

            // Second trigger: a route that is still watching its sensor must now fire
            pulseFeedback("8812");

            assertTrue(observable.isSwitched(),
                "the route must still be monitoring its sensor after an unsatisfied condition");
        }
        finally
        {
            route.disable();
        }
    }

    /**
     * A route run BY HAND runs whatever its conditions say: they hold back the route's own firing only (the s88
     * monitor thread and the editor's Test button), not the play button, the right-click Execute item or a route tile
     * (`behaviour/routes.md` section 7a).
     *
     * MUTATION: add the monitor's `hasConditions() && !conditions.evaluate(network)` guard to `execRoute` and this
     * fails.
     */
    @Test
    public void testARouteRunByHandIgnoresItsConditions() throws Exception
    {
        MarklinAccessory observable = model.newSwitch(288, MM2, false);

        assertFalse(observable.isSwitched(), "precondition: the observed switch starts straight");

        model.newFeedback(8831, null);
        model.setFeedbackState("8831", false);

        List<RouteCommand> commands = new ArrayList<>();
        commands.add(RouteCommand.RouteCommandAccessory(288, MM2, true));

        List<RouteCommand> conditions = new ArrayList<>();
        conditions.add(RouteCommand.RouteCommandFeedback(8831, true));

        MarklinRoute route = new MarklinRoute(model, "X8B6 manual route", 9803, commands, 0,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, NodeExpression.fromList(conditions));

        try
        {
            assertFalse(route.getConditions().evaluate(model),
                "precondition: the condition has to be UNSATISFIED, or this test is about a route "
                + "that was free to run anyway");

            route.execRoute(false);

            // `execRoute` runs on a thread of its own - *"must be a thread for the UI to update
            // correctly"* - so the answer is waited for rather than read straight away.
            for (int waited = 0; waited < 60 && !observable.isSwitched(); waited++)
            {
                Thread.sleep(50);
            }

            assertTrue(observable.isSwitched(),
                "a route run by hand was held back by its conditions.  They belong to the trigger - "
                + "the person pressing play can see the railway and the condition cannot - and the "
                + "help text is what names which firing they hold back (X8-B6)");
        }
        finally
        {
            route.disable();
        }
    }

    /**
     * A delay the railway will not honor is not a delay the editor shows: `execRoute` honors a command's own delay only
     * when it is the larger of it and `DEFAULT_SLEEP_MS`.  Reached by reflection (private statics on a window class).
     *
     * MUTATION: return `asked` unchanged from `delayTheRailwayWillUse` and the first two claims fail; raise zero as
     * well and the third does.
     */
    @Test
    public void testADelayBelowTheFloorIsShownAsTheFloor() throws Exception
    {
        java.lang.reflect.Method floor =
            Class.forName("org.traincontrol.gui.route.RouteEditorWindow")
                .getDeclaredMethod("delayTheRailwayWillUse", int.class);

        floor.setAccessible(true);

        java.lang.reflect.Method typed =
            Class.forName("org.traincontrol.gui.route.RouteEditorWindow")
                .getDeclaredMethod("delayOf", String.class, int.class);

        typed.setAccessible(true);

        int min = org.traincontrol.marklin.MarklinRoute.DEFAULT_SLEEP_MS;

        assertEquals(floor.invoke(null, 100), min,
            "a delay of 100 was shown as 100, and the railway waits " + min + " (X8V-C7)");

        assertEquals(typed.invoke(null, "100", 0), min,
            "a delay of 100 TYPED into the cell was kept as 100 (X8-C2)");

        // ZERO IS NOT A DELAY.  It means "none asked for", which is what an untouched row holds, and
        // raising it would put a pause on every command in every route.
        assertEquals(floor.invoke(null, 0), 0,
            "zero was raised to the floor, which would give every command in every route a pause it "
            + "was never given");

        assertEquals(typed.invoke(null, "", 300), 0,
            "clearing the cell no longer clears the delay");

        // AND ABOVE THE FLOOR NOTHING MOVES, which is what says this is a floor and not a default.
        assertEquals(floor.invoke(null, 3200), 3200, "a delay above the floor was changed");

        assertEquals(floor.invoke(null, min), min, "a delay exactly at the floor was changed");

        // The three-way spacing is built on top of the floor and must stay above it, or it is
        // silently inert - its own comment says so.
        assertTrue(org.traincontrol.marklin.MarklinRoute.THREEWAY_ROUTE_DELAY_MS > min,
            "THREEWAY_ROUTE_DELAY_MS has fallen to or below the floor, so the gap it exists to leave "
            + "between a three-way's two commands is no longer being left");
    }

    /**
     * A route file that fails half way through leaves nothing watching a sensor: routes built before the malformed
     * entry are armed by their constructor and must not stay so.  Asserted by the railway (pulse the sensor, ask
     * whether the turnout moved); the fixture route is built with `auto` false and the JSON edited to say true.
     *
     * MUTATION: take the `catch` out of `parseRoutesFromJson` and this fails, reporting that the turnout was thrown by
     * a route that exists nowhere.
     */
    @Test
    public void testAHalfReadRouteFileLeavesNothingWatchingASensor() throws Exception
    {
        final int sensor = 8841;
        final int turnout = 289;

        model.newFeedback(sensor, null);
        model.setFeedbackState(String.valueOf(sensor), false);

        MarklinAccessory acc = model.getAccessoryByAddress(turnout, MarklinAccessory.accessoryDecoderType.MM2);

        acc.setSwitched(false);

        List<RouteCommand> commands = new ArrayList<>();
        commands.add(RouteCommand.RouteCommandAccessory(turnout, MM2, true));

        // auto=false, so nothing is armed by building the fixture itself.
        MarklinRoute fixture = new MarklinRoute(model, "A1 orphan probe", 9811, commands, sensor,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

        org.json.JSONObject valid = fixture.toJSON();

        valid.put("auto", true);

        JSONArray routes = new JSONArray();

        routes.put(valid);

        // The shape testInvalidInput already uses as a file that throws: a route with nothing but a
        // name.
        routes.put(new org.json.JSONObject().put("name", "incomplete"));

        org.json.JSONObject file = new org.json.JSONObject();

        file.put("routes", routes);

        try
        {
            model.parseRoutesFromJson(file.toString());

            fail("the malformed second entry was accepted, so this test proves nothing");
        }
        catch (Exception expected)
        {
        }

        // Let anything that was armed reach its blocking wait, as testDisableAndReEnable... does.
        Thread.sleep(600);

        pulseFeedback(String.valueOf(sensor));

        assertFalse(acc.isSwitched(),
            "the sensor was pulsed and the turnout moved, so a route built by a parse that then threw "
            + "is still watching its sensor.  It is in no database and on no list, so nothing in the "
            + "program can stop it before a restart (S14-A1)");
    }

    /**
     * A route parked during an import and released afterwards still watches its sensor.  Not driven through
     * `importRoutes` (it deletes every route in the operator's own database); the mechanism is asserted at the route:
     * parked, released, still firing.
     *
     * MUTATION: make `enable()` a no-op and this fails.
     */
    @Test
    public void testAParkedRouteStillFiresOnceItIsReleased() throws Exception
    {
        final int sensor = 8851;
        final int turnout = 291;

        model.newFeedback(sensor, null);
        model.setFeedbackState(String.valueOf(sensor), false);

        MarklinAccessory acc = model.getAccessoryByAddress(turnout, MarklinAccessory.accessoryDecoderType.MM2);

        acc.setSwitched(false);

        List<RouteCommand> commands = new ArrayList<>();
        commands.add(RouteCommand.RouteCommandAccessory(turnout, MM2, true));

        MarklinRoute route = new MarklinRoute(model, "A1 release probe", 9812, commands, sensor,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null);

        try
        {
            // Let the monitor the constructor started reach its wait, then park it the way the import
            // does between the parse and the database.
            Thread.sleep(600);

            route.disable();

            // Released once it is held, as importRoutes does after newRoute succeeds.
            route.enable();
            route.executeAutoRoute();

            pulseFeedback(String.valueOf(sensor));

            assertTrue(acc.isSwitched(),
                "a route that was disabled and re-enabled no longer fires on its sensor, so every "
                + "automatic route in an imported file would arrive switched off (S14-A1)");
        }
        finally
        {
            route.disable();
        }
    }

    /**
     * A speed outside 0-100 is clamped where the command is built, in the FACTORY, which covers `fromLine`, `fromJSON`
     * and the CS3 import.  A negative is not clamped to zero: `-1` is the instant stop `execRoute` reads.
     *
     * MUTATION: store `speed` unchanged in `RouteCommandLocomotiveSpeed` and the first two claims fail.
     */
    @Test
    public void testASpeedOutsideTheRangeIsClampedWhereTheCommandIsBuilt() throws Exception
    {
        assertEquals(RouteCommand.RouteCommandLocomotiveSpeed("Test loc 1", 150).getSpeed(), 100,
            "a speed of 150 was stored as given.  execRoute passes it to setSpeed, where _setSpeed "
            + "discards an out-of-range value and the head re-transmits its PREVIOUS speed while every "
            + "member is sent 100 (S14-B2)");

        assertEquals(RouteCommand.RouteCommandLocomotiveSpeed("Test loc 1", -5).getSpeed(), -1,
            "a negative speed must normalise to -1, which is what execRoute reads as an instant stop - "
            + "not to 0, which would turn a stop command into a speed command");

        // AND INSIDE THE RANGE NOTHING MOVES, which is what makes this a clamp rather than a default.
        assertEquals(RouteCommand.RouteCommandLocomotiveSpeed("Test loc 1", 0).getSpeed(), 0,
            "zero is a speed");

        assertEquals(RouteCommand.RouteCommandLocomotiveSpeed("Test loc 1", 100).getSpeed(), 100,
            "the top of the range is unchanged");

        assertEquals(RouteCommand.RouteCommandLocomotiveSpeed("Test loc 1", 40).getSpeed(), 40,
            "an ordinary speed is unchanged");

        assertEquals(RouteCommand.RouteCommandLocomotiveSpeed("Test loc 1", -1).getSpeed(), -1,
            "instant stop survives the clamp");

        // AND THE TWO PARSERS NOW AGREE, which is the divergence the finding is about.  The text form
        // clamped already; the JSON form is the one that did not.
        RouteCommand viaJson = RouteCommand.fromJSON(
            RouteCommand.RouteCommandLocomotiveSpeed("Test loc 1", 100).toJSON());

        assertEquals(viaJson.getSpeed(), 100, "the JSON round trip changed the speed");
    }

    /**
     * A route read from a file arrives disabled, whatever the file says.  Adam: *"They should not be armed. The user
     * can choose to do this when they are ready."*  Driven through `parseRoutesFromJson`, not `importRoutes`.
     *
     * MUTATION: remove the `route.disable()` from the parse loop and this fails.
     */
    @Test
    public void testARouteReadFromAFileArrivesDisabled() throws Exception
    {
        List<RouteCommand> commands = new ArrayList<>();
        commands.add(RouteCommand.RouteCommandAccessory(293, MM2, true));

        // Built with auto false so the fixture itself arms nothing; the FILE then asks for auto.
        MarklinRoute fixture = new MarklinRoute(model, "A1 arrival probe", 9813, commands, 8861,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

        org.json.JSONObject asked = fixture.toJSON();

        asked.put("auto", true);

        assertTrue(asked.getBoolean("auto"), "precondition: the file asks for an enabled route");

        org.json.JSONObject file = new org.json.JSONObject();

        file.put("routes", new JSONArray().put(asked));

        List<MarklinRoute> parsed = model.parseRoutesFromJson(file.toString());

        assertEquals(parsed.size(), 1, "the file should have produced one route");

        assertFalse(parsed.get(0).isEnabled(),
            "a route read from a file came back armed.  Constructing a MarklinRoute parks a thread on "
            + "its s88, so it is watching the railway before anything holds it - and the operator, not "
            + "the file, decides when an imported route starts driving (Adam, 2026-09-10)");

        // And the rest of the route is intact, so this is not passing because the parse produced
        // something empty.
        assertEquals(parsed.get(0).getS88(), 8861, "control: the route came back with its sensor");

        assertEquals(parsed.get(0).getRoute().size(), 1, "control: and with its command");
    }

    /**
     * An ACTIVE route, exported and read back, arrives switched off (MT-352), through the real exporter and parser.
     * The route is asserted to have been exported as ACTIVE, or the claim could be true for the wrong reason.
     *
     * MUTATION: remove the `route.disable()` from `parseRoutesFromJson` and this fails.
     */
    @Test
    public void testAnExportedRouteComesBackDisarmed() throws Exception
    {
        final int sensor = 8881;

        model.newFeedback(sensor, null);

        List<RouteCommand> commands = new ArrayList<>();
        commands.add(RouteCommand.RouteCommandAccessory(301, MM2, true));

        // Built disarmed so that building the FIXTURE arms nothing, then exported as active - which is
        // the state an operator's own automatic route is in.
        MarklinRoute fixture = new MarklinRoute(model, "MT352 active route", 9831, commands, sensor,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

        assertTrue(model.newRoute(fixture), "could not register the route this test needs");

        try
        {
            model.getRoute("MT352 active route").enable();

            String json = model.exportRoutes();

            // THE FILE REALLY SAYS ACTIVE.  Without this the claim below passes on an export that never
            // asked for an automatic route.
            org.json.JSONArray exported = new org.json.JSONObject(json).getJSONArray("routes");

            boolean found = false;

            for (int i = 0; i < exported.length(); i++)
            {
                org.json.JSONObject each = exported.getJSONObject(i);

                if (!"MT352 active route".equals(each.optString("name"))) continue;

                found = true;

                assertTrue(each.optBoolean("auto"),
                    "the export did not record the route as active, so reading it back proves nothing");
            }

            assertTrue(found, "the exported file does not contain the route this test made");

            // And back in through the real parser.
            int cameBack = 0;

            for (MarklinRoute back : model.parseRoutesFromJson(json))
            {
                if (!"MT352 active route".equals(back.getName())) continue;

                cameBack++;

                assertFalse(back.isEnabled(),
                    "a route exported as active came back armed.  Constructing a route parks a thread on "
                    + "its s88, so it would be watching the railway before anything held it - and the "
                    + "operator, not the file, decides when an imported route starts driving (Adam, "
                    + "2026-09-10)");

                assertEquals(back.getS88(), sensor, "control: the sensor survived the round trip");

                assertEquals(back.getRoute().size(), 1, "control: the command survived it too");
            }

            assertEquals(cameBack, 1, "the route that was exported did not come back from the parser, so what it came"
                + " back as was never asked");
        }
        finally
        {
            model.getRoute("MT352 active route").disable();

            model.deleteRoute("MT352 active route");
        }
    }

    /**
     * A route may only ever have one monitor thread.
     *
     * disable() just clears a flag; the thread stays parked in its feedback wait until the sensor next
     * fires.  Re-enabling before that happens used to start a second monitor, and the route then fired
     * once per monitor on every trigger.  applyAutonomyRouteActivations produces exactly this sequence
     * when one autonomy configuration omits the route and the next one includes it.
     */
    @Test
    public void testDisableAndReEnableDoesNotStartASecondMonitor() throws Exception
    {
        model.newFeedback(8821, null);
        model.setFeedbackState("8821", false);

        List<RouteCommand> commands = new ArrayList<>();
        commands.add(RouteCommand.RouteCommandAccessory(287, MM2, true));

        MarklinRoute route = new MarklinRoute(model, "A6 single monitor route", 9802, commands, 8821,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null);

        try
        {
            // Let the monitor started by the constructor reach its blocking wait
            Thread.sleep(600);

            route.disable();
            route.enable();

            assertFalse(route.executeAutoRoute(),
                "the parked monitor is still alive, so a second one must not be started");
        }
        finally
        {
            route.disable();
        }
    }

    @Test
    public void testExpressions() throws Exception
    {
        // Generate random expressions and verify consistency
        for (int i = 0; i < 20; i++)
        {
            String randomExpr = generateRandomExpression();
            System.out.println("---");
            System.out.println(randomExpr);
            System.out.println("---");
            NodeExpression node = NodeExpression.fromTextRepresentation(randomExpr, model);
            String textRepresentation = NodeExpression.toTextRepresentation(node, model);            
            NodeExpression parsedNode = NodeExpression.fromTextRepresentation(textRepresentation, model);
            assertEquals(node, parsedNode);
        }
    }

    private String generateRandomExpression() throws Exception
    {
        return generateRandomExpression(RANDOM.nextInt(MAX_NUM_COMMANDS) + 1);
    }

    private String generateRandomExpression(int remainingCommands) throws Exception
    {
        StringBuilder sb = new StringBuilder();
        int numCommands = remainingCommands > 1 ? RANDOM.nextInt(remainingCommands - 1) + 1 : 1;
        boolean useParens = RANDOM.nextBoolean();
        boolean useOr = RANDOM.nextBoolean();
        boolean useAnd = RANDOM.nextBoolean();

        if (useParens)
        {
            sb.append("(");
        }

        for (int i = 0; i < numCommands; i++)
        {
            if (RANDOM.nextBoolean())
            {
                int address = 50 + RANDOM.nextInt(10);
                boolean setting = RANDOM.nextBoolean();
                String command = RouteCommand.RouteCommandAccessory(address, MM2, setting).toLine(model.getAccessoryByAddress(address, MarklinAccessory.accessoryDecoderType.MM2));
                sb.append(command);
            }
            else
            {
                int address = 5 + RANDOM.nextInt(5);
                boolean setting = RANDOM.nextBoolean();
                String command = RouteCommand.RouteCommandFeedback(address, setting).toLine(null);
                sb.append(command);
            }

            // 20% likelihood of generating a nested expression
            if (remainingCommands > 1 && RANDOM.nextInt(100) < 20)
            {
                sb.append(" AND ");
                sb.append(generateRandomExpression(remainingCommands - numCommands));
            }
            
            if (i < numCommands - 1)
            {
                sb.append(" AND ");
            }
        }

        if (useParens)
        {
            sb.append(")");
        }

        if (useOr && RANDOM.nextBoolean())
        {
            sb.append("\nOR\n");
            sb.append(generateRandomExpression(remainingCommands - numCommands));
        }
        else if (useAnd && RANDOM.nextBoolean())
        {
            sb.append("\nAND\n");
            sb.append(generateRandomExpression(remainingCommands - numCommands));
        }

        return sb.toString();
    }

    /**
     * Adding and removing a route from the database
     */
    @Test
    public void testAddRemoveRoute()
    {   
        List<MarklinRoute> currentRoutes = new ArrayList<>(model.getRoutes());
        List<Integer> currentIds = new ArrayList<>();
        List<String> currentRouteNames = new ArrayList<>(model.getRouteList());
        
        for (String r : model.getRouteList())
        {
            currentIds.add(model.getRoute(r).getId());
        }
        
        MarklinRoute newRoute = null;
        
        while (newRoute == null) 
        {
            MarklinRoute newRouteCandidate = generateRandomRoute();
            
            if (!currentIds.contains(newRouteCandidate.getId()) && !currentRouteNames.contains(newRouteCandidate.getName()))
            {
                newRoute = newRouteCandidate;
                break;
            }
        }
        
        System.out.println(newRoute.toVerboseString());
        model.newRoute(newRoute);
        
        assertEquals(model.getRoute(newRoute.getName()), newRoute,
            "the route must come back out of the model as it went in");

        model.deleteRoute(newRoute.getName());

        assertEquals(model.getRouteList(), currentRouteNames,
            "deleting the route must restore the original list");

        assertNull(model.getRoute(newRoute.getName()), "the route must be gone after deletion");
        
        List<MarklinRoute> finalRoutes = new ArrayList<>(model.getRoutes());

        assertTrue(new HashSet<>(finalRoutes).equals(new HashSet<>(currentRoutes)));
    }

    /**
     * Setting a delay by address must work on a route that also contains locomotive commands.
     *
     * MarklinRoute.setDelay walks every command looking for a matching address, but getAddress() is
     * only meaningful for accessory and feedback commands - it parses the ADDRESS entry of the command
     * config, which locomotive commands do not have.  A locomotive command appearing before the target
     * accessory therefore aborts the whole call.
     *
     * This is the shared root cause behind the CS3 import failure below; it is exercised here directly
     * because it is protocol-independent.
     */
    @Test
    public void testSetDelayOnRouteContainingLocomotiveCommands()
    {
        List<RouteCommand> commands = new ArrayList<>();

        // The locomotive does not need to exist - only the command's shape matters here
        commands.add(RouteCommand.RouteCommandLocomotiveSpeed("Delay Test Loc", 40));
        commands.add(RouteCommand.RouteCommandLocomotiveDirection("Delay Test Loc", DIR_FORWARD));
        commands.add(RouteCommand.RouteCommandAccessory(5, MM2, true));

        MarklinRoute route = new MarklinRoute(model, "Mixed delay route", 9701, commands, 0,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

        route.setDelay(5, 1500);

        assertEquals(route.getRoute().get(2).getDelay(), 1500,
            "the delay should have been applied to the accessory at address 5");

        assertEquals(route.getRoute().get(0).getDelay(), 0,
            "the locomotive speed command should be untouched");

        assertEquals(route.getRoute().get(1).getDelay(), 0,
            "the locomotive direction command should be untouched");
    }

    /**
     * A CS3 route that starts a locomotive and then throws a switch after a delay must import intact.
     *
     * The item order is what the CS3 editor produces when the operator sets a speed and then schedules
     * an accessory a couple of seconds later.  parseRoutesCS3 appends the speed command first, so the
     * subsequent setDelay call for the accessory walks over it - see the test above.  The resulting
     * exception is swallowed by the per-route handler, and the entire route is dropped from the import
     * with only a generic "could not be parsed" message.
     *
     * Note the reverse ordering (accessory first) imports fine, as does the same route without a
     * delay, so nothing but the ordering plus the delay is required to lose the route.
     */
    @Test
    public void testCS3RouteWithLocomotiveCommandThenDelayedAccessory()
    {
        CS2File parser = new CS2File(null, model);

        JSONArray locs = new JSONArray(
            "[{\"internname\": \"loc_mixed\", \"name\": \"CS3 Mixed Route Loc\"}]");

        JSONArray mags = new JSONArray(
            "[{\"id\": 1, \"address\": 7, \"prot\": \"mm\", \"typ\": \"linksweiche\", \"states\": 2}]");

        JSONArray routes = new JSONArray(
            "[{\"id\": \"9702\", \"name\": \"Mixed CS3 route\", \"items\": ["
          + "  {\"typ\": \"speed\", \"lok\": \"loc_mixed\", \"wert\": 500, \"key\": \"000\"},"
          + "  {\"typ\": \"mag\", \"magnetartikel\": \"1\", \"stellung\": \"1\", \"sekunde\": 2, \"key\": \"001\"}"
          + "]}]");

        List<MarklinRoute> parsed = parser.parseRoutesCS3(routes, mags, locs);

        assertEquals(parsed.size(), 1,
            "a route mixing a locomotive command with a delayed accessory must not be dropped");

        MarklinRoute route = parsed.get(0);

        assertEquals(route.getRoute().size(), 2,
            "both the speed command and the accessory should be present");

        assertTrue(route.getRoute().get(0).isLocomotiveSpeed(),
            "the speed command should come first");

        assertTrue(route.getRoute().get(1).isAccessory(),
            "the accessory should come second");

        assertEquals(route.getRoute().get(1).getDelay(), 2000,
            "the accessory's 2 second delay should have survived the import");
    }

    /**
     * Adding and removing a route from the database
     * @throws java.lang.IllegalAccessException
     * @throws java.lang.NoSuchFieldException
     */
    @Test
    public void testJSONImport() throws IllegalArgumentException, IllegalAccessException, NoSuchFieldException, Exception
    {   
        List<MarklinRoute> currentRoutes = new ArrayList<>(model.getRoutes());

        // A floor: if this were empty, the equals() below would compare empty-to-empty and pass no
        // matter what exportRoutes/parseRoutesFromJson actually did.
        assertFalse(currentRoutes.isEmpty(),
            "the model has no routes to export - this test would pass vacuously");

        String json = model.exportRoutes();

        List<MarklinRoute> finalRoutes = model.parseRoutesFromJson(json);

        for (MarklinRoute current : currentRoutes)
        {
            for (MarklinRoute finalr : finalRoutes)
            {
                if (finalr.getName().equals(current.getName()) && !current.equals(finalr))
                {
                    System.out.println("EXPECTED: ");
                    System.out.println(current);
                    System.out.println("GOT: ");
                    System.out.println(finalr);
                    System.out.println("=========================");
                }
            }  
        }

        assertSameApartFromArming(currentRoutes, finalRoutes);
    }

    /**
     * Two lists of routes hold the same routes, except that the parsed ones are disarmed (`MarklinRoute.equals`
     * compares `enabled`).
     */
    private static void assertSameApartFromArming(List<MarklinRoute> expected, List<MarklinRoute> actual)
    {
        assertEquals(actual.size(), expected.size(), "the round trip changed the number of routes");

        for (int i = 0; i < expected.size(); i++)
        {
            MarklinRoute was = expected.get(i);
            MarklinRoute now = actual.get(i);

            assertEquals(now.getName(), was.getName(), "route " + i + " came back under another name");
            assertEquals(now.getId(), was.getId(), "route " + was.getName() + " changed id");
            assertEquals(now.getS88(), was.getS88(), "route " + was.getName() + " changed sensor");
            assertEquals(now.getTriggerType(), was.getTriggerType(),
                "route " + was.getName() + " changed trigger type");
            assertEquals(now.getConditions(), was.getConditions(),
                "route " + was.getName() + " changed conditions");
            assertEquals(now.getRoute(), was.getRoute(),
                "route " + was.getName() + " changed commands");

            assertFalse(now.isEnabled(),
                "route " + was.getName() + " came back armed from a file.  Constructing a route parks a "
                + "thread on its s88, and the operator - not the file - decides when an imported route "
                + "starts driving the railway (Adam, 2026-09-10)");
        }
    }
    
    @Test
    public void testConstants() throws Exception
    {
        assertEquals(MarklinAccessory.stringToAccessoryType("Switch"), MarklinAccessory.accessoryType.SWITCH);
        assertEquals(MarklinAccessory.stringToAccessoryType("switch"), MarklinAccessory.accessoryType.SWITCH);
        assertEquals(MarklinAccessory.stringToAccessoryType("SWITCH"), MarklinAccessory.accessoryType.SWITCH);
        assertEquals(MarklinAccessory.stringToAccessoryType(" SwITCH "), MarklinAccessory.accessoryType.SWITCH);
        
        boolean excepted = false;
        
        try
        {
            MarklinAccessory.stringToAccessoryType(" blah ");
        }
        catch (Exception e)
        {
            excepted = true;
        }
        
        assertEquals(excepted, true);
        
        assertEquals(MarklinAccessory.stringToAccessoryType("Signal"), MarklinAccessory.accessoryType.SIGNAL);
        assertEquals(MarklinAccessory.stringToAccessoryType("signal"), MarklinAccessory.accessoryType.SIGNAL);
        assertEquals(MarklinAccessory.stringToAccessoryType("SIGNAL"), MarklinAccessory.accessoryType.SIGNAL);
        assertEquals(MarklinAccessory.stringToAccessoryType(" SiGNAL "), MarklinAccessory.accessoryType.SIGNAL);
        
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting("turn"), true);
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting("red"), true);
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting("TURN"), true);
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting("RED"), true);
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting(" Turn"), true);
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting(" Red"), true);
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting("green"), false);
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting("straight"), false);
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting("GREEN"), false);
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting("STRAIGHT"), false);
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting("Green "), false);
        assertEquals(MarklinAccessory.stringAccessorySettingToSetting("Straight "), false);
        
        assertEquals(MarklinAccessory.toAccessorySettingString(Accessory.accessoryType.SWITCH, 1, MM2.toString(), true), "Switch 1,turn");
        assertEquals(MarklinAccessory.toAccessorySettingString(Accessory.accessoryType.SWITCH, 3, MM2.toString(), false), "Switch 3,straight");
        assertEquals(MarklinAccessory.toAccessorySettingString(Accessory.accessoryType.SIGNAL, 2, MM2.toString(), false), "Signal 2,green");
        assertEquals(MarklinAccessory.toAccessorySettingString(Accessory.accessoryType.SIGNAL, 4, MM2.toString(), true), "Signal 4,red");
        
        assertEquals(MarklinAccessory.toAccessorySettingString(Accessory.accessoryType.SWITCH, 1, DCC.toString(), false), "Switch 1 DCC,straight");
        assertEquals(MarklinAccessory.toAccessorySettingString(Accessory.accessoryType.SWITCH, 3, DCC.toString(), true), "Switch 3 DCC,turn");
        assertEquals(MarklinAccessory.toAccessorySettingString(Accessory.accessoryType.SIGNAL, 5, DCC.toString(), false), "Signal 5 DCC,green");
        assertEquals(MarklinAccessory.toAccessorySettingString(Accessory.accessoryType.SIGNAL, 6, DCC.toString(), true), "Signal 6 DCC,red");
        
        
        assertEquals(MarklinAccessory.accessoryTypeToPrettyString(Accessory.accessoryType.SWITCH), "Switch");
        assertEquals(MarklinAccessory.accessoryTypeToPrettyString(Accessory.accessoryType.SIGNAL), "Signal");
        
        assertEquals(MarklinAccessory.switchedToAccessorySetting(true, Accessory.accessoryType.SWITCH), Accessory.accessorySetting.TURN);
        assertEquals(MarklinAccessory.switchedToAccessorySetting(false, Accessory.accessoryType.SWITCH), Accessory.accessorySetting.STRAIGHT);
        assertEquals(MarklinAccessory.switchedToAccessorySetting(true, Accessory.accessoryType.SIGNAL), Accessory.accessorySetting.RED);
        assertEquals(MarklinAccessory.switchedToAccessorySetting(false, Accessory.accessoryType.SIGNAL), Accessory.accessorySetting.GREEN);
    }

    /**
     * A typed setting is read whatever its case and spaces; anything else is no setting, and the true/false reading
     * refuses it, naming what was typed.
     *
     * MUTATION: drop the `trim()` in `Accessory.stringToAccessorySetting`, or read GREEN as true in
     * `stringAccessorySettingToSetting`, and this fails.
     */
    @Test
    public void testATypedAccessorySettingIsReadAsBefore() throws Exception
    {
        for (Accessory.accessorySetting a : Accessory.accessorySetting.values())
        {
            String name = a.toString();
            assertEquals(Accessory.stringToAccessorySetting(name), a);
            assertEquals(Accessory.stringToAccessorySetting(" " + name.toLowerCase(java.util.Locale.ROOT) + " "), a);
            assertEquals(Accessory.stringToAccessorySetting(name.charAt(0) + name.substring(1).toLowerCase(java.util.Locale.ROOT)), a);
            assertEquals(Accessory.stringAccessorySettingToSetting(" " + name + " "), a == Accessory.accessorySetting.RED
                || a == Accessory.accessorySetting.TURN, "red and turn are true, green and straight false");
        }

        assertNull(Accessory.stringToAccessorySetting(null));
        assertNull(Accessory.stringToAccessorySetting("blah"));
        assertNull(Accessory.stringToAccessorySetting("tur n"));

        for (String bad : new String[] {null, " Blah "})
        {
            Exception refused = expectThrows(Exception.class, () -> Accessory.stringAccessorySettingToSetting(bad));
            assertEquals(refused.getMessage(), org.traincontrol.util.I18n.f("acc.invalidAccessorySetting",
                bad == null ? null : "blah"), "the refusal names what was typed, trimmed and in lower case");
        }
    }


    /**
     * Under a Turkish language setting a capital I lowercases to a dotless one, and the settings with an I in them are
     * still read (D352).
     *
     * MUTATION: lowercase with the default locale in `Accessory.stringToAccessorySetting`, and this fails.
     */
    @Test
    public void testATypedAccessorySettingIsReadUnderATurkishLocale() throws Exception
    {
        underTurkish(() ->
        {
            for (String typed : new String[] {"straight", "STRAIGHT", " Straight "})
            {
                assertEquals(Accessory.stringToAccessorySetting(typed), Accessory.accessorySetting.STRAIGHT, typed);
                assertFalse(Accessory.stringAccessorySettingToSetting(typed), typed);
            }

            assertTrue(Accessory.stringAccessorySettingToSetting("TURN"));
            return null;
        });
    }

    /**
     * A typed accessory type is read under a Turkish language setting (FR-328).
     *
     * MUTATION: lowercase with the default locale in `Accessory.stringToAccessoryType`, and this fails.
     */
    @Test
    public void testATypedAccessoryTypeIsReadUnderATurkishLocale() throws Exception
    {
        underTurkish(() ->
        {
            for (String typed : new String[] {"switch", "SWITCH", " Switch "})
            {
                assertEquals(Accessory.stringToAccessoryType(typed), Accessory.accessoryType.SWITCH, typed);
            }

            for (String typed : new String[] {"signal", "SIGNAL", " Signal "})
            {
                assertEquals(Accessory.stringToAccessoryType(typed), Accessory.accessoryType.SIGNAL, typed);
            }
            return null;
        });
    }

    /**
     * The custom track kinds keep their icon file names under a Turkish language setting (FR-328).
     *
     * MUTATION: lowercase with the default locale in `LayoutDiagramComponent.getTypeName`, and this fails.
     */
    @Test
    public void testTheCustomIconNamesAreTheSameUnderATurkishLocale() throws Exception
    {
        underTurkish(() ->
        {
            for (org.traincontrol.base.LayoutDiagramComponent.componentType type
                : org.traincontrol.base.LayoutDiagramComponent.componentType.values())
            {
                String name = new org.traincontrol.base.LayoutDiagramComponent(type, 0, 0, 0, 0, 0, 0,
                    Accessory.accessoryDecoderType.MM2).getTypeName();
                assertFalse(name.contains("\u0131"), type + " got " + name);
            }

            return null;
        });
    }

    /**
     * A page index written in capitals keeps its page ids and blocks under a Turkish language setting (D384), and so
     * does one with the Turkish dotless or dotted I (final316 C4).
     *
     * MUTATION: lowercase with the default locale in `LayoutDiagram.readLayoutIndexIds`, and this fails; the same with
     * Locale.ROOT alone in any of the three key and block checks.
     */
    @Test
    public void testACapitalizedPageIndexIsReadUnderATurkishLocale() throws Exception
    {
        java.io.File folder = java.nio.file.Files.createTempDirectory("turkishIndex").toFile();
        java.io.File config = new java.io.File(folder, "config");
        java.io.File index = new java.io.File(config, "gleisbild.cs2");
        folder.deleteOnExit();
        config.deleteOnExit();
        index.deleteOnExit();
        assertTrue(config.mkdir());
        for (String i : new String[] {"I", "\u0131", "\u0130"})
        {
            java.nio.file.Files.write(index.toPath(), java.util.Arrays.asList(
                "[gleisbild]", "VERS" + i + "ON", " .MAJOR=1", "SEITE", " ." + i + "D=7", " .NAME=Main", " .XOFFSET=2"));

            underTurkish(() ->
            {
                String path = folder.getAbsolutePath();
                assertEquals(org.traincontrol.base.LayoutDiagram.readLayoutIndexIds(path),
                    Collections.singletonMap("Main", 7), "the page id, " + i);
                assertEquals(org.traincontrol.base.LayoutDiagram.readLayoutIndexPageExtras(path),
                    Collections.singletonMap("Main", Collections.singletonList(" .XOFFSET=2")), "the page's keys, " + i);
                assertEquals(org.traincontrol.base.LayoutDiagram.readLayoutIndexExtras(path), Collections.emptyList(),
                    "the blocks TrainControl writes itself are not kept as foreign ones, " + i);
                return null;
            });
        }
    }

    /**
     * Block names written in capitals are read under a Turkish language setting (D384).
     *
     * MUTATION: lowercase `_type` with the default locale in `CS2File.parseFile`, and this fails.
     */
    @Test
    public void testCapitalizedBlockNamesAreReadUnderATurkishLocale() throws Exception
    {
        underTurkish(() ->
        {
            List<String> types = new ArrayList<>();

            for (java.util.Map<String, String> block : CS2File.parseFile(new java.io.BufferedReader(
                new java.io.StringReader("[gleisbild]\nARTIKEL\n .id=1\nSEITE\n .id=2\n"))))
            {
                types.add(block.get("_type"));
            }

            assertEquals(types, java.util.Arrays.asList("artikel", "seite"));
            return null;
        });
    }

    /**
     * Route lines typed in capitals are read, and kept apart per locomotive, under a Turkish language setting (D384),
     * also with the Turkish dotless or dotted I (final316 C4).
     *
     * MUTATION: lowercase with the default locale in `RouteCommand.parseLine`'s direction prefix, and this fails; the
     * same with Locale.ROOT alone there or in `RouteCapture.identifyingFieldsOf`.
     */
    @Test
    public void testCapitalizedRouteLinesAreReadUnderATurkishLocale() throws Exception
    {
        underTurkish(() ->
        {
            assertEquals(RouteCommand.fromLine("LOCDIR,Big Boy,BACKWARD", false),
                RouteCommand.RouteCommandLocomotiveDirection("Big Boy", DIR_BACKWARD));
            assertEquals(org.traincontrol.base.RouteCapture.filterConfigCommands("LOCDIR,A,forward\nLOCDIR,B,forward"),
                "LOCDIR,A,forward\nLOCDIR,B,forward", "two locomotives' directions merged into one");
            assertEquals(RouteCommand.fromLine("LOCD\u0131R,Big Boy,BACKWARD", false),
                RouteCommand.RouteCommandLocomotiveDirection("Big Boy", DIR_BACKWARD));
            assertEquals(org.traincontrol.base.RouteCapture.filterConfigCommands("LOCD\u0130R,A,forward\nLOCD\u0130R,B,forward"),
                "LOCD\u0130R,A,forward\nLOCD\u0130R,B,forward", "two directions with a Turkish I merged into one");
            return null;
        });
    }

    /**
     * The speed, function and auto locomotive lines are read in capitals and mixed case, in any language (D387).
     *
     * MUTATION: match `locspeed,`, `locfunc,` or `autoloc,` without lowercasing in `RouteCommand.parseLine`, and this
     * fails.
     */
    @Test
    public void testSpeedFunctionAndAutoLinesAreReadInAnyCase() throws Exception
    {
        underTurkish(() ->
        {
            for (String line : new String[] {"locspeed,Big Boy,40,2", "locfunc,Big Boy,3,1", "autoloc,Big Boy,5,0"})
            {
                String word = line.substring(0, line.indexOf(','));

                for (String typed : new String[] {word.toUpperCase(java.util.Locale.ROOT),
                    word.substring(0, 3).toUpperCase(java.util.Locale.ROOT) + word.substring(3)})
                {
                    assertEquals(RouteCommand.fromLine(typed + line.substring(word.length()), false),
                        RouteCommand.fromLine(line, false), typed);
                }
            }

            return null;
        });
    }

    /**
     * A program using the Java API reads the locomotive lines typed in capitals, and an autoloc condition typed in
     * capitals, in the default language and under Turkish (D387, MT-1184).
     *
     * MUTATION: match `locspeed,` without lowercasing in `RouteCommand.parseLine`, and this fails in the default
     * language.
     */
    @Test
    public void testTheApiReadsCapitalizedLocomotiveLinesInAnyLanguage() throws Exception
    {
        Callable<Object> check = () ->
        {
            for (String line : new String[] {"locspeed,Big Boy,40,2", "locfunc,Big Boy,3,1", "autoloc,Big Boy,5,0",
                "locdir,Big Boy,backward"})
            {
                int comma = line.indexOf(',');
                String typed = line.substring(0, comma).toUpperCase(java.util.Locale.ROOT) + line.substring(comma);
                assertEquals(RouteCommand.fromLine(typed, false), RouteCommand.fromLine(line, false), typed);
            }

            assertEquals(NodeExpression.toTextRepresentation(NodeExpression.fromTextRepresentation(
                "AUTOLOC,Big Boy,5,0\nAND\nAutoLoc,Big Boy,6", null), null), "autoloc,Big Boy,5,0\nAND\nautoloc,Big Boy,6");
            return null;
        };

        check.call();
        underTurkish(check);
    }

    /**
     * The accessory names and lines the program builds read back under a Turkish language setting (D384, FR-328).
     *
     * MUTATION: lowercase with the default locale in `Accessory.accessoryTypeToPrettyString`, and this fails;
     * the same in `Accessory.toAccessorySettingString`, and the round trip fails.
     */
    @Test
    public void testAccessoryNamesAndLinesReadBackUnderATurkishLocale() throws Exception
    {
        underTurkish(() ->
        {
            assertEquals(Accessory.accessoryTypeToPrettyString(Accessory.accessoryType.SIGNAL), "Signal");
            assertEquals(Accessory.accessoryTypeToPrettyString(Accessory.accessoryType.SWITCH), "Switch");
            String line = Accessory.toAccessorySettingString(Accessory.accessoryType.SWITCH, 5, "MM2", false);
            assertEquals(line, "Switch 5,straight");
            assertEquals(RouteCommand.fromLine(line, true).getType(), TYPE_ACCESSORY, line);
            return null;
        });
    }

    /**
     * An accessory's printed state keeps its plain letters under a Turkish language setting (D384).
     *
     * MUTATION: lowercase with the default locale in `Accessory.toString`, and this fails.
     */
    @Test
    public void testAnAccessoryPrintsItsStateUnderATurkishLocale() throws Exception
    {
        underTurkish(() ->
        {
            String printed = new MarklinAccessory(model, 3998, Accessory.accessoryType.SWITCH, MM2, "Sw", false, 0).toString();
            assertTrue(printed.contains("State: straight"), printed);
            return null;
        });
    }

    /**
     * The log line for an accessory's echo keeps its plain letters under a Turkish language setting (D384).
     *
     * MUTATION: lowercase with the default locale in `MarklinAccessory.parseMessage`'s log line, and this fails.
     */
    @Test
    public void testAnAccessoryEchoIsLoggedUnderATurkishLocale() throws Exception
    {
        final List<String> logged = new ArrayList<>();
        java.util.logging.Logger logger = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());
        java.util.logging.Handler handler = new java.util.logging.Handler()
        {
            @Override
            public void publish(java.util.logging.LogRecord record)
            {
                logged.add(record.getMessage());
            }

            @Override
            public void flush()
            {
            }

            @Override
            public void close()
            {
            }
        };
        logger.addHandler(handler);

        try
        {
            underTurkish(() ->
            {
                MarklinAccessory acc = new MarklinAccessory(model, 3999, Accessory.accessoryType.SWITCH, MM2,
                    "Sw Turkish echo", true, 0);
                acc.parseMessage(support.Packets.accessoryEcho(acc, false));
                return null;
            });
        }
        finally
        {
            logger.removeHandler(handler);
        }

        assertTrue(logged.toString().contains("Sw Turkish echo straight"), logged.toString());
    }

    /**
     * A route line 3.1.5 wrote under a Turkish language setting, with the dotless i, is read as before in any language,
     * and so is a setting with the dotted capital I (final316 C4).
     *
     * MUTATION: drop the Turkish I from `Util.foldCase` or from `RouteCommand.parseLine`'s accessory pattern, or use
     * Locale.ROOT alone in `Accessory.stringToAccessorySetting` or `Accessory.stringToAccessoryType`, and this fails.
     */
    @Test
    public void testALineWrittenUnderATurkishSettingIsReadAsBefore() throws Exception
    {
        Callable<Object> check = () ->
        {
            assertEquals(RouteCommand.fromLine("Sw\u0131tch 5,stra\u0131ght", false),
                RouteCommand.fromLine("Switch 5,straight", false));
            assertEquals(Accessory.stringToAccessoryType(RouteCommand.fromLine("Sw\u0131tch 5,stra\u0131ght", true)
                .getAccessoryType()), Accessory.accessoryType.SWITCH);
            assertEquals(Accessory.stringToAccessoryType(RouteCommand.fromLine("S\u0131gnal 6,red", true).getAccessoryType()),
                Accessory.accessoryType.SIGNAL);
            assertEquals(Accessory.stringToAccessorySetting("STRA\u0130GHT"), Accessory.accessorySetting.STRAIGHT);
            return null;
        };

        check.call();
        underTurkish(check);
    }

    /**
     * The route word is taken off in any case, so the route is found by its name (D387).
     *
     * MUTATION: strip the word with a case-sensitive replace in `RouteCommand.parseLine`, and this fails.
     */
    @Test
    public void testTheRouteWordIsTakenOffInAnyCase() throws Exception
    {
        for (String typed : new String[] {"Route Yard", "ROUTE Yard", "route Yard", "rOUTE Yard"})
        {
            RouteCommand command = RouteCommand.fromLine(typed, false);
            assertEquals(command.getType(), TYPE_ROUTE, typed);
            assertEquals(command.getName(), "Yard", typed);
        }
    }

    /**
     * A second copy's port clash is still recognized by its message under a Turkish language setting (D384).
     *
     * MUTATION: lowercase with the default locale, or Locale.ROOT alone, in `TrainControl.isPortInUse`, and this fails.
     */
    @Test
    public void testAPortClashIsRecognizedUnderATurkishLocale() throws Exception
    {
        java.lang.reflect.Method inUse = Class.forName("TrainControl").getDeclaredMethod("isPortInUse",
            Throwable.class);
        inUse.setAccessible(true);

        underTurkish(() ->
        {
            assertEquals(inUse.invoke(null, new Exception("Address Already In Use")), true);
            assertEquals(inUse.invoke(null, new Exception("Address Already \u0130n Use")), true, "the dotted I");
            return null;
        });
    }

    /**
     * Exporting route to JSON
     * @throws IllegalArgumentException
     * @throws IllegalAccessException
     * @throws NoSuchFieldException 
     */
    @Test
    public void testJSONExportImport() throws IllegalArgumentException, IllegalAccessException, NoSuchFieldException, Exception
    {   
        List<MarklinRoute> currentRoutes = new ArrayList<>(model.getRoutes());
        List<Integer> currentIds = new ArrayList<>();
        List<String> currentRouteNames = new ArrayList<>(model.getRouteList());
                
        for (String r : model.getRouteList())
        {
            currentIds.add(model.getRoute(r).getId());
        }
        
        List<MarklinRoute> newRoutes = new ArrayList();
        
        while (newRoutes.size() < RANDOM.nextInt(40) + 1) 
        {
            MarklinRoute newRouteCandidate = generateRandomRoute();
            
            if (!currentIds.contains(newRouteCandidate.getId()) && !currentRouteNames.contains(newRouteCandidate.getName())
                    && model.getRoute(newRouteCandidate.getName()) == null
            )
            {
                newRoutes.add(newRouteCandidate);

                // The id has to join the ones already in use, or this loop only ever checks the
                // candidate against routes that existed before it started.  Ids are drawn from
                // nextInt(1000), so two generated routes collided a few percent of the time - and the
                // route database is keyed by id, so the second silently evicted the first from it.  The
                // evicted route was then missing from the export, missing again after the re-import,
                // and getRoute(name) returned null for a route this list still expects to exist.
                //
                // Names needed no such fix: getRoute(name) below sees routes added earlier in this loop.
                currentIds.add(newRouteCandidate.getId());

                model.newRoute(newRouteCandidate);
            }
        }
        
        String json = model.exportRoutes();
        
        List<MarklinRoute> finalRoutes = model.parseRoutesFromJson(json);

        // Routes in JSON should equal routes in model, except for the arming: a parsed route is disarmed whatever the
        // file says.  The routes in the model at this point have not been through a file and may be armed.
        assertSameApartFromArming(model.getRoutes(), finalRoutes);

        assertTrue(!model.getRoutes().equals(currentRoutes));
        
        // Actually import the routes into the model
        model.importRoutes(json);
        assertEquals(model.getRoutes(), finalRoutes, "importing must reproduce the exported routes");

        for (MarklinRoute r : newRoutes)
        {
            // All routes will be disabled because importRoutes first deletes all existing routes
            model.getRoute(r.getName()).disable();

            assertEquals(model.getRoute(r.getName()), r,
                "each imported route must match the one that was exported");
        }
        
        // Line export
        for (MarklinRoute r : newRoutes)
        {
            for (RouteCommand rc : r.getRoute())
            {
                MarklinAccessory a = null;
                if (rc.isAccessory())
                {
                    a = model.getAccessoryByAddress(rc.getAddress(), 
                            MarklinAccessory.determineAccessoryDecoderType(rc.getAccessoryType()));
                }
                
                RouteCommand rc2 = RouteCommand.fromLine(rc.toLine(a), false);
                                
                assertEquals(rc, rc2);
            }
        }
        
        // Cleanup
        for (MarklinRoute r : newRoutes)
        {
            model.deleteRoute(r.getName());
        }
        
        for (MarklinRoute r : newRoutes)
        {
            assertNull(model.getRoute(r.getName()), "route " + r.getName() + " must be gone");
        }

        assertEquals(model.getRouteList(), currentRouteNames,
            "the route list must be back to its original state");
    }
        
    /**
     * A route read from an autonomy file that omits "triggerType" gets the documented
     * CLEAR_THEN_OCCUPIED default.
     *
     * fromJSON used to leave the field null, and the monitor's "== CLEAR_THEN_OCCUPIED" test then fell
     * through to waiting for occupied-then-clear - so the route fired on the opposite edge of the sensor
     * from the one the file meant, for the whole session.
     *
     * "auto" is false so that constructing the route does not start a live monitor thread.
     */
    @Test
    public void testRouteFromJSONDefaultsToClearThenOccupied()
    {
        org.json.JSONObject json = new org.json.JSONObject();
        json.put("name", "C13 default trigger type");
        json.put("id", 9601);
        json.put("s88", 88);
        json.put("auto", false);

        assertEquals(MarklinRoute.fromJSON(json, model).getTriggerType(),
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            "an absent triggerType must mean clear-then-occupied, not the opposite edge");

        // An explicit value is still honored
        json.put("triggerType", MarklinRoute.s88Triggers.OCCUPIED_THEN_CLEAR.toString());

        assertEquals(MarklinRoute.fromJSON(json, model).getTriggerType(),
            MarklinRoute.s88Triggers.OCCUPIED_THEN_CLEAR);
    }

    /**
     * A malformed route line is reported as a readable error rather than an unchecked exception.
     *
     * Every branch of the parser splits user-entered text on commas and calls Integer.parseInt on the
     * pieces, so a truncated line or a non-numeric address escaped as ArrayIndexOutOfBoundsException or
     * NumberFormatException.  Those bypassed the friendly error.invalidLine message the parser produces
     * in its other branches, and reached the route editor as a raw stack trace instead of a message.
     */
    @Test
    public void testMalformedRouteLinesReportAReadableError()
    {
        String[] malformed = {
            "Switch abc,turn",      // address does not match the accessory pattern
            "Switch 5",             // no setting at all
            "locdir,MyLoc",         // truncated before the direction
            "locdir",               // truncated before everything
            "locspeed,MyLoc,abc",   // non-numeric speed
            "locfunc,MyLoc,3",      // truncated before the state
            "autoloc,MyLoc",        // truncated before the s88
            "Switch 5,turn,abc"     // non-numeric delay
        };

        for (String line : malformed)
        {
            try
            {
                RouteCommand.fromLine(line, false);

                fail("expected a readable error for: " + line);
            }
            catch (Exception e)
            {
                assertFalse(e instanceof RuntimeException,
                    line + " threw an unchecked " + e.getClass().getSimpleName()
                    + " instead of a readable error");

                assertNotNull(e.getMessage(), line + " produced no message");
            }
        }
    }

    /**
     * The conversion above must not swallow lines that are actually valid.
     */
    @Test
    public void testValidRouteLinesStillParse() throws Exception
    {
        assertNotNull(RouteCommand.fromLine("Switch 5,turn", false));
        assertNotNull(RouteCommand.fromLine("Switch 5,turn,200", false));
        assertNotNull(RouteCommand.fromLine("5,1", false));
        assertNotNull(RouteCommand.fromLine("locspeed,MyLoc,50", false));
        assertNotNull(RouteCommand.fromLine("locdir,MyLoc,forward", false));
        assertNotNull(RouteCommand.fromLine("locfunc,MyLoc,3,1", false));
        assertNotNull(RouteCommand.fromLine("autoloc,MyLoc,14", false));
    }

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        testRoutes.model = support.TestStation.simulated();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
    }

    @BeforeMethod
    public void setUpMethod() throws Exception
    {
    }

    @AfterMethod
    public void tearDownMethod() throws Exception
    {
    }

    /**
     * A route nothing else is using, so these tests cannot collide with the database they run against.
     */
    private static MarklinRoute unusedRoute()
    {
        MarklinRoute candidate = generateRandomRoute();

        while (model.getRoute(candidate.getName()) != null || model.getRoute(candidate.getId()) != null)
        {
            candidate = generateRandomRoute();
        }

        return candidate;
    }

    /**
     * Editing a route keeps it in the autonomy "Activate routes" selection (MT-272): `editRoute` deletes and re-adds,
     * and `deleteRoute` strips the id out of `activateRouteIDs`, so every such door must restore it.
     *
     * MUTATION: removing the restore from `editRoute` fails the second assertion; removing it from the `syncWithCS2`
     * refresh is not covered here (that path needs a Central Station; MT-272 carries it).
     */
    @Test
    public void testEditingARouteKeepsItActivated() throws Exception
    {
        MarklinRoute route = unusedRoute();

        assertTrue(model.newRoute(route), "precondition: the route must be added");

        final String name = route.getName();
        final Integer id = route.getId();

        java.util.List<Integer> selection = model.getAutoLayout().getActivateRouteIDs();

        final boolean wasThere = selection.contains(id);

        try
        {
            if (!wasThere) selection.add(id);

            assertTrue(model.getAutoLayout().getActivateRouteIDs().contains(id),
                "precondition: the route has to be in the selection, or the assertion below is "
                + "satisfied by it never having been there");

            assertTrue(model.editRoute(name, name + " edited", route.getRoute(), route.getS88(),
                route.getTriggerType(), false, null),
                "precondition: the edit itself must succeed, or nothing below is exercised");

            assertTrue(model.getAutoLayout().getActivateRouteIDs().contains(id),
                "editing a route dropped it from the autonomy Activate-routes selection.  editRoute "
                + "deletes and re-adds, deleteRoute strips the id, and nothing put it back - so the "
                + "save on the way out writes the shortened list and the next launch leaves the "
                + "route switched off, some sessions after the edit that caused it (AC2-A1)");
        }
        finally
        {
            if (!wasThere) model.getAutoLayout().getActivateRouteIDs().remove(id);

            model.deleteRoute(name + " edited");
            model.deleteRoute(name);
        }
    }
    /**
     * Editing a route keeps its Central Station lock, which the menu guards Delete and Change Route ID on.  Enable/
     * Disable Automatic Execution is not gated on the lock but reaches `editRoute` (and `BulkEnableOrDisable` applies
     * it to every matching route).
     *
     * MUTATION: remove the `wasLocked` restore from `editRoute` and this fails.
     */
    @Test
    public void testEditingARouteKeepsItsLock() throws Exception
    {
        MarklinRoute route = unusedRoute();

        assertTrue(model.newRoute(route), "precondition: the route must be added");

        final String name = route.getName();
        final Integer id = route.getId();

        try
        {
            model.getRoute(name).setLocked(true);

            assertTrue(model.getRoute(name).isLocked(),
                "precondition: the route has to be locked, or the assertion below is about a route "
                + "that never was");

            assertTrue(model.editRoute(name, name, route.getRoute(), route.getS88(),
                route.getTriggerType(), false, null),
                "precondition: the edit itself must succeed, or nothing below is exercised");

            assertTrue(model.getRoute(name) != null && model.getRoute(name).isLocked(),
                "editing a route unlocked it.  editRoute deletes and re-adds, the re-added route's "
                + "lock defaults to false, and the two menu items beside Enable/Disable Automatic "
                + "Execution - Delete and Change Route ID - are behind exactly that lock (X8-B5)");

            // AND IT IS STILL THE SAME ROUTE, which is what says the lock was carried rather than
            // some other route now answering to the name.
            assertEquals(model.getRoute(name).getId(), (int) id,
                "the route came back under a different id");
        }
        finally
        {
            model.deleteRoute(name);
        }
    }

    /**
     * editRoute refuses what it cannot do, says so in its return value, and damages nothing.
     *
     * It edits by delete-then-re-add, so a rename onto a name another route already holds used to
     * delete the original and then decline to add it back - losing the route. The check moved into the
     * model precisely so it would not depend on one dialog; this pins both halves of that: the boolean
     * is false, and both routes are still there afterwards.
     */
    @Test
    public void testEditRouteRefusesWithoutLosingTheRoute() throws Exception
    {
        MarklinRoute first = unusedRoute();
        MarklinRoute second = unusedRoute();

        while (second.getName().equals(first.getName()) || second.getId() == first.getId())
        {
            second = unusedRoute();
        }

        assertTrue(model.newRoute(first), "precondition: the first route must be added");
        assertTrue(model.newRoute(second), "precondition: the second route must be added");

        final String firstName = first.getName();
        final String secondName = second.getName();

        try
        {
            assertFalse(model.editRoute("no route is called this", "anything", new ArrayList<>(), 0,
                MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
                "editing a route that does not exist must be refused rather than reported as done");

            assertFalse(model.editRoute(firstName, secondName, first.getRoute(), first.getS88(),
                first.getTriggerType(), false, null),
                "renaming onto a name another route already holds must be refused");

            assertNotNull(model.getRoute(firstName),
                "the refusal has to come before the delete - the route being renamed must survive it");
            assertNotNull(model.getRoute(secondName),
                "and so must the route whose name it collided with");
        }
        finally
        {
            model.deleteRoute(firstName);
            model.deleteRoute(secondName);
        }
    }

    /**
     * And it still succeeds, so the test above is not passing because everything is refused.
     */
    @Test
    public void testEditRouteSucceedsWhenNothingIsInTheWay() throws Exception
    {
        MarklinRoute route = unusedRoute();

        assertTrue(model.newRoute(route), "precondition: the route must be added");

        final String original = route.getName();
        final String renamed = original + " renamed";

        try
        {
            assertTrue(model.editRoute(original, renamed, route.getRoute(), route.getS88(),
                route.getTriggerType(), false, null),
                "an edit with nothing in its way must report success");

            assertNotNull(model.getRoute(renamed), "and the new name must resolve");
            assertNull(model.getRoute(original), "while the old one must not");
        }
        finally
        {
            model.deleteRoute(renamed);
            model.deleteRoute(original);
        }
    }

    /**
     * Executing an unknown route name must be a no-op, not an NPE.
     *
     * execRoute is routeDB.getByName(name).execRoute(false) - null dereference.  The UI passes
     * names from live lists, but the programmatic API reaches this directly, and
     * ProgrammaticControlExample literally calls execRoute("SomeRoute").  getLocAddress twenty
     * lines up was fixed for exactly this shape.
     */
    @Test
    public void testExecutingAnUnknownRouteNameIsANoOp()
    {
        try
        {
            model.execRoute("UC-C6 no such route");
        }
        catch (NullPointerException e)
        {
            fail("an unknown route name must log and return, not NPE");
        }
    }

    /**
     * Deleting a route on the activation list must work whatever list the caller handed over.
     *
     * Layout.setActivateRouteIDs stores the caller's list verbatim, and deleteRoute later mutates it
     * with remove().  testAutoLayout passes Collections.singletonList - immutable - and its teardown
     * has thrown UnsupportedOperationException on every run since 2025-11-29, invisibly (a TestNG
     * configuration error, not a failing test), leaving "Testcase Route 1" undeleted in the session.
     *
     * The model must not take ownership of a caller's list without copying it.
     */
    @Test
    public void testDeletingAnActivationListedRouteSurvivesAnImmutableList() throws Exception
    {
        MarklinRoute r = new MarklinRoute(model, "UC immutable activation", 46901,
            new LinkedList<>(), 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false,
            NodeExpression.fromList(new ArrayList<>()));

        model.newRoute(r);

        try
        {
            model.getAutoLayout().setActivateRouteIDs(Collections.singletonList(r.getId()));

            try
            {
                model.deleteRoute("UC immutable activation");
            }
            catch (UnsupportedOperationException e)
            {
                fail("deleteRoute mutated the caller's own list - the model must copy what it is "
                    + "handed, not take ownership of it");
            }

            assertNull(model.getRoute("UC immutable activation"),
                "and the route is actually gone, not stranded by the failed removal");
        }
        finally
        {
            // Leave nothing behind for later tests in this class, whichever way it went
            model.getAutoLayout().setActivateRouteIDs(new LinkedList<>());

            if (model.getRoute("UC immutable activation") != null)
            {
                model.getAutoLayout().getActivateRouteIDs().clear();
                model.deleteRoute("UC immutable activation");
            }
        }
    }

    /**
     * A delay of zero is the same command as no delay at all.
     *
     * setDelay(0) used to store DELAY=0 in the config map, but toLine only emits positive delays -
     * so a command built with an explicit zero stopped equalling its own line round trip.  The
     * randomized JSON export test draws setDelay(random.nextInt(1000)) behind a coin flip, which is
     * a 1-in-2000 flake per direction command; one seed finally hit it.
     */
    @Test
    public void testAZeroDelayIsTheSameAsNoDelay() throws Exception
    {
        RouteCommand explicit = RouteCommand.RouteCommandLocomotiveDirection("Zero Delay Loc", DIR_FORWARD);
        explicit.setDelay(0);

        RouteCommand bare = RouteCommand.RouteCommandLocomotiveDirection("Zero Delay Loc", DIR_FORWARD);

        assertEquals(explicit, bare, "an explicit zero delay is the same command as none");

        assertEquals(RouteCommand.fromLine(explicit.toLine(null), false), explicit,
            "and it survives its own line round trip");

        // A positive delay still round-trips with its value
        explicit.setDelay(250);

        assertEquals(explicit.getDelay(), 250);
        assertEquals(RouteCommand.fromLine(explicit.toLine(null), false), explicit);

        // And setting it back to zero clears it again
        explicit.setDelay(0);

        assertEquals(explicit, bare, "zero clears a previously set delay");
    }

    /**
     * A running train is at the sensor it last reached, not at one further along its path (OB-250): "X at T" must not
     * read "the Point that holds the train", which every Point of a locked path does.
     *
     * MUTATION: ask which Point holds the train again, and this fails.
     */
    @Test
    public void testARunningTrainIsAtTheSensorItLastReached() throws Exception
    {
        final int a = 8841, p = 8842, q = 8843, b = 8844;

        newClearFeedbacks(a, p, q, b);

        model.parseAuto("{"
            + "\"points\": ["
            + " {\"name\": \"O250 A\", \"station\": true, \"s88\": " + a + "},"
            + " {\"name\": \"O250 P\", \"station\": false, \"s88\": " + p + "},"
            + " {\"name\": \"O250 Q\", \"station\": false, \"s88\": " + q + "},"
            + " {\"name\": \"O250 B\", \"station\": true, \"s88\": " + b + "}"
            + "],"
            + "\"edges\": ["
            + " {\"start\": \"O250 A\", \"end\": \"O250 P\"}, {\"start\": \"O250 P\", \"end\": \"O250 Q\"},"
            + " {\"start\": \"O250 Q\", \"end\": \"O250 B\"}, {\"start\": \"O250 B\", \"end\": \"O250 Q\"},"
            + " {\"start\": \"O250 Q\", \"end\": \"O250 P\"}, {\"start\": \"O250 P\", \"end\": \"O250 A\"}"
            + "],"
            + "\"minDelay\": 0, \"maxDelay\": 0, \"defaultLocSpeed\": 30"
            + "}");

        final org.traincontrol.automation.Layout rail = model.getAutoLayout();

        assertTrue(rail != null && rail.isValid(), "precondition: the line did not load");
        rail.setSimulate(false);

        final String name = model.getLocList().get(0);

        final org.traincontrol.base.Locomotive x = model.getLocByName(name);

        assertTrue(rail.moveLocomotive(name, "O250 A", false), "precondition: the train is not at A");

        // A TO B, asked about Q and B while on the way to P
        runAndAsk(rail, x, new String[] {"O250 A", "O250 P", "O250 Q", "O250 B"}, new int[] {a, p, q, b});

        // AND B TO A, asked about P and A, so a hash order that favors one end is caught at the other
        runAndAsk(rail, x, new String[] {"O250 B", "O250 Q", "O250 P", "O250 A"}, new int[] {b, q, p, a});
    }

    /**
     * During a run, the sensor the run last reached answers "X at T" first (OB-250), even where nothing records the
     * train standing anywhere yet.
     *
     * MUTATION: drop the last-milestone line from `ViewListener.trainStandsAt`, and this fails.
     */
    @Test
    public void testTheLastMilestoneAnswersFirst()
    {
        org.traincontrol.automation.Layout running = new org.traincontrol.automation.Layout(null)
        {
            @Override
            public void waitForTheRunToRecord(org.traincontrol.base.Locomotive l, long atMostMs)
            {
            }

            @Override
            public String getLatestMilestoneS88(org.traincontrol.base.Locomotive loc)
            {
                return "12";
            }

            @Override
            public org.traincontrol.automation.Point whereTheTrainIs(org.traincontrol.base.Locomotive loc)
            {
                return null;
            }
        };

        assertTrue(org.traincontrol.model.ViewListener.trainStandsAt(running, null, "12"),
            "a train whose run last reached sensor 12 is not at 12: the run's milestone is not asked");

        assertFalse(org.traincontrol.model.ViewListener.trainStandsAt(running, null, "13"),
            "control: a train is at a sensor its run has not reached");
    }

    /** Creates each of the feedbacks, new to the station, and sets it clear. */
    private static void newClearFeedbacks(int... sensors)
    {
        for (int s : sensors)
        {
            model.newFeedback(s, null);
            model.setFeedbackState(String.valueOf(s), false);
        }
    }

    /**
     * Starts the train along the path on a daemon thread named `name`, waits up to `waitMs` for it to be under way, and
     * returns the thread; `off` finishes the message "the train did not set ..." if it never is.
     */
    private static Thread startRun(final org.traincontrol.automation.Layout rail, final org.traincontrol.base.Locomotive x,
        final List<org.traincontrol.automation.Edge> path, String name, long waitMs, String off) throws Exception
    {
        Thread run = new Thread(() -> rail.executePath(path, x, 30, null), name);

        run.setDaemon(true);
        run.start();

        long until = System.currentTimeMillis() + waitMs;

        while (!(x.getSpeed() > 0 && rail.getActiveLocomotives().containsKey(x)) && System.currentTimeMillis() < until)
        {
            Thread.sleep(50);
        }

        assertTrue(x.getSpeed() > 0 && rail.getActiveLocomotives().containsKey(x), "precondition: the train did not set "
            + off + ": " + org.traincontrol.automation.Layout.getLastError());

        return run;
    }

    /**
     * Runs the train along four Points, asking where it is before it reaches the second: at the first, and at neither the
     * third nor the fourth.
     */
    private static void runAndAsk(final org.traincontrol.automation.Layout rail, final org.traincontrol.base.Locomotive x,
        String[] at, int[] s88) throws Exception
    {
        final List<org.traincontrol.automation.Edge> path = java.util.Arrays.asList(
            rail.getEdge(at[0], at[1]), rail.getEdge(at[1], at[2]), rail.getEdge(at[2], at[3]));

        assertFalse(path.contains(null), "precondition: no path from " + at[0] + " to " + at[3]);

        Thread run = startRun(rail, x, path, "OB-250 " + at[0] + " to " + at[3], 10000, "off from " + at[0]);

        try
        {
            for (int beyond = 2; beyond < 4; beyond++)
            {
                assertFalse(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(x.getName(), s88[beyond]), model),
                    "a train on its way from " + at[0] + ", short of " + at[1] + ", was said to be at " + at[beyond]
                    + "'s sensor - one it has not reached (OB-250)");
            }

            assertTrue(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(x.getName(), s88[0]), model), "a train"
                + " that has reached nothing since it left " + at[0] + " was not said to be at " + at[0] + "'s sensor");
        }
        finally
        {
            for (int next = 1; next < 4; next++)
            {
                model.setFeedbackState(String.valueOf(s88[next]), true);
                Thread.sleep(500);
            }

            run.join(15000);

            for (int next = 1; next < 4; next++) model.setFeedbackState(String.valueOf(s88[next]), false);
        }

        assertFalse(run.isAlive(), "precondition: the run from " + at[0] + " did not end");
    }

    /**
     * "Train X at sensor T" is answered for the moment it is asked, the run's bookkeeping caught up first (OB-250): a
     * route fired by a sensor asks within `FEEDBACK_DURATION_THRESHOLD` before the driver records it, so it waits only
     * while the train stands on the sensor its run is waiting for.
     *
     * MUTATION: wait for the sensor ahead again, or not at all, and this fails.
     */
    @Test
    public void testATrainIsAtTheSensorItHasJustReachedNotTheOneBefore() throws Exception
    {
        final int a = 8851, p = 8852, q = 8853, b = 8854;

        newClearFeedbacks(a, p, q, b);

        model.parseAuto("{"
            + "\"points\": ["
            + " {\"name\": \"C1 A\", \"station\": true, \"s88\": " + a + "},"
            + " {\"name\": \"C1 P\", \"station\": false, \"s88\": " + p + "},"
            + " {\"name\": \"C1 Q\", \"station\": false, \"s88\": " + q + "},"
            + " {\"name\": \"C1 B\", \"station\": true, \"s88\": " + b + "}"
            + "],"
            + "\"edges\": ["
            + " {\"start\": \"C1 A\", \"end\": \"C1 P\"}, {\"start\": \"C1 P\", \"end\": \"C1 Q\"},"
            + " {\"start\": \"C1 Q\", \"end\": \"C1 B\"}"
            + "],"
            + "\"minDelay\": 0, \"maxDelay\": 0, \"defaultLocSpeed\": 30"
            + "}");

        final org.traincontrol.automation.Layout rail = model.getAutoLayout();

        assertTrue(rail != null && rail.isValid(), "precondition: the line did not load");
        rail.setSimulate(false);

        final String name = model.getLocList().get(0);

        final org.traincontrol.base.Locomotive x = model.getLocByName(name);

        assertTrue(rail.moveLocomotive(name, "C1 A", false), "precondition: the train is not at A");

        final List<org.traincontrol.automation.Edge> path = java.util.Arrays.asList(
            rail.getEdge("C1 A", "C1 P"), rail.getEdge("C1 P", "C1 Q"), rail.getEdge("C1 Q", "C1 B"));

        Thread run = startRun(rail, x, path, "RSA56-C1 run", 10000, "off");

        try
        {
            // THE SENSOR IT IS HEADING FOR, before it gets there: no, at once
            final boolean[] answer = new boolean[1];

            Thread asking = new Thread(() -> answer[0] = Route.evaluate(
                RouteCommand.RouteCommandAutoLocomotive(name, p), model), "RSA56-C1 asking ahead");

            asking.setDaemon(true);
            asking.start();
            asking.join(1500);

            assertFalse(asking.isAlive(), "asked whether the train is at the sensor it is heading for, before it gets there,"
                + " the condition waited for the train to arrive - a route fired by another sensor fires seconds late, at"
                + " the arrival, and watches nothing meanwhile (RSA56-C1)");

            assertFalse(answer[0], "a train short of the sensor it is heading for was said to be at it");

            // THE SENSOR IT HAS JUST REACHED, asked inside the run's 200 ms before it records it: at P, not at A
            model.setFeedbackState(String.valueOf(p), true);

            assertFalse(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(name, a), model), "a train that has just"
                + " reached P was said to be still at A - the route its arrival at P fired asked before the run had"
                + " recorded P (RSA56-C1)");

            assertTrue(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(name, p), model), "a train that has just"
                + " reached P was not said to be at P");
        }
        finally
        {
            for (int next : new int[] {p, q, b})
            {
                model.setFeedbackState(String.valueOf(next), true);
                Thread.sleep(500);
            }

            run.join(15000);

            for (int next : new int[] {p, q, b}) model.setFeedbackState(String.valueOf(next), false);
        }

        assertFalse(run.isAlive(), "precondition: the run did not end");
    }

    /**
     * A train turning at a reversing point on its way is answered at once, not after the turn (up to three seconds):
     * a sensor the run has already recorded is not waited for.
     *
     * MUTATION: wait while the pending sensor reads occupied, recorded or not, and this fails.
     */
    @Test
    public void testATurningTrainIsAnsweredWithoutWaitingForTheTurn() throws Exception
    {
        final int a = 8961, r = 8962, c = 8963;

        newClearFeedbacks(a, r, c);

        model.parseAuto("{"
            + "\"points\": ["
            + " {\"name\": \"T57 A\", \"station\": true, \"s88\": " + a + "},"
            + " {\"name\": \"T57 R\", \"station\": false, \"reversing\": true, \"s88\": " + r + "},"
            + " {\"name\": \"T57 C\", \"station\": true, \"s88\": " + c + "}"
            + "],"
            + "\"edges\": [ {\"start\": \"T57 A\", \"end\": \"T57 R\"}, {\"start\": \"T57 R\", \"end\": \"T57 C\"} ],"
            + "\"minDelay\": 2, \"maxDelay\": 2, \"defaultLocSpeed\": 30"
            + "}");

        final org.traincontrol.automation.Layout rail = model.getAutoLayout();

        assertTrue(rail != null && rail.isValid(), "precondition: the line did not load: "
            + (rail == null ? "no railway" : rail.getInvalidReason()));

        final String name = model.getLocList().get(0);

        final org.traincontrol.base.Locomotive x = model.getLocByName(name);

        assertTrue(rail.moveLocomotive(name, "T57 A", false), "precondition: the train is not at A");

        final List<org.traincontrol.automation.Edge> path = java.util.Arrays.asList(
            rail.getEdge("T57 A", "T57 R"), rail.getEdge("T57 R", "T57 C"));

        Thread run = startRun(rail, x, path, "RSA57-C1 run", 15000, "off");

        try
        {
            // AT THE REVERSING POINT: the run records R, then turns, R still pending, for the two-second pause
            model.setFeedbackState(String.valueOf(r), true);

            long until = System.currentTimeMillis() + 3000;

            while (!String.valueOf(r).equals(rail.getLatestMilestoneS88(x)) && System.currentTimeMillis() < until)
            {
                Thread.sleep(20);
            }

            assertEquals(rail.getLatestMilestoneS88(x), String.valueOf(r), "precondition: the run did not record R");

            long asked = System.currentTimeMillis();

            boolean atA = Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(name, a), model);

            long took = System.currentTimeMillis() - asked;

            assertFalse(atA, "a train that has reached R was said to be still at A");

            assertTrue(took < 1000, "asked during the train's turn at R, a condition about it waited " + took + " ms for"
                + " the turn - a route fires that much late (RSA57-C1)");

            assertTrue(Route.evaluate(RouteCommand.RouteCommandAutoLocomotive(name, r), model), "a train turning at R was"
                + " not said to be at R");
        }
        finally
        {
            Thread.sleep(2500);

            model.setFeedbackState(String.valueOf(r), false);
            model.setFeedbackState(String.valueOf(c), true);

            run.join(15000);

            model.setFeedbackState(String.valueOf(c), false);
        }

        assertFalse(run.isAlive(), "precondition: the run did not end");
    }

    /**
     * Stop & Reverse Direction, with a wait after it, comes back the same through the database a route is saved in and
     * loaded from, and through Export Routes and the route import (FR-264).
     *
     * MUTATION: drop the KEY_REVERSE branch from `RouteCommand.fromJSON` and the import brings it back as Forward.
     */
    @Test
    public void testStopAndReverseDirectionSurvivesSaveLoadExportAndImport() throws Exception
    {
        final String name = "RT stop and reverse";
        final String loc = model.getLocList().get(0);

        RouteCommand reverse = RouteCommand.locomotiveReverse(loc);

        reverse.setDelay(500);

        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandLocomotiveSpeed(loc, 40));
        commands.add(reverse);
        commands.add(RouteCommand.RouteCommandLocomotiveSpeed(loc, 30));

        assertTrue(model.newRoute(name, 8897, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the route was not made");

        try
        {
            // The database: each route is saved as a MarklinSimpleComponent and read back by restoreState's reader
            assertEquals(((org.traincontrol.marklin.MarklinSimpleComponent) throughTheDatabase(
                new org.traincontrol.marklin.MarklinSimpleComponent(model.getRoute(name)))).getRoute(), commands,
                "Stop & Reverse Direction did not come back from the database as it was saved");

            String json = model.exportRoutes();

            model.importRoutes(json);

            assertNotNull(model.getRoute(name), "the import lost the route");

            assertEquals(model.getRoute(name).getRoute(), commands,
                "Stop & Reverse Direction did not come back through Export Routes and the import");

            assertTrue(model.getRoute(name).getRoute().get(1).isLocomotiveReverse(), "the reversal came back as something"
                + " else: " + model.getRoute(name).getRoute().get(1));
        }
        finally
        {
            model.deleteRoute(name);
        }
    }

    /**
     * Stop & Reverse Direction is saved, in the database and in Export Routes, as a Forward Locomotive Direction with a
     * marker (FR-264): types and fields 3.1.2 knows, so 3.1.2 reads the whole file and runs that step as Forward.
     *
     * MUTATION: give the reversal a commandType of its own and 3.1.2 reads neither the database nor the export.
     */
    @Test
    public void testStopAndReverseDirectionIsSavedAsAForwardDirection() throws Exception
    {
        RouteCommand reverse = RouteCommand.locomotiveReverse(model.getLocList().get(0));

        org.json.JSONObject json = reverse.toJSON();

        assertEquals(json.getString("type"), TYPE_LOCOMOTIVE_DIRECTION.toString(), "the export names a command type 3.1.2"
            + " does not know: " + json);
        assertEquals(json.getJSONObject("state").getString(RouteCommand.KEY_DIRECTION), DIR_FORWARD.toString(),
            "3.1.2 would not read the export's reversal as Forward: " + json);

        RouteCommand saved = (RouteCommand) throughTheDatabase(reverse);

        assertEquals(saved.getType(), TYPE_LOCOMOTIVE_DIRECTION, "the database holds a command type 3.1.2 cannot read,"
            + " which loses it the whole file");
        assertEquals(saved.getCommandConfig().get(RouteCommand.KEY_DIRECTION), DIR_FORWARD.toString(),
            "3.1.2 would not read the database's reversal as Forward: " + saved);
        assertTrue(saved.isLocomotiveReverse(), "this version read its own save as something else: " + saved);
        assertTrue(saved.toString().startsWith("Locomotive Stop & Reverse Direction:"), "the log names the reversal as something"
            + " else: " + saved);
    }

    /** What the database's writer and restoreState's reader make of an object. */
    private static Object throughTheDatabase(Object saved) throws Exception
    {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();

        try (java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(bytes))
        {
            out.writeObject(saved);
        }

        try (java.io.ObjectInputStream in = model.databaseReader(new java.io.ByteArrayInputStream(bytes.toByteArray())))
        {
            return in.readObject();
        }
    }

    /**
     * A REVERSE marker counts by its value, not by being there (FR-264): "false", as a file edited by hand may hold,
     * leaves a plain Locomotive Direction, from a route file and from the database.
     *
     * MUTATION: test `has(KEY_REVERSE)` in `RouteCommand.fromJSON` instead of its value and the import reverses it.
     */
    @Test
    public void testAFalseReverseMarkerIsAPlainDirection() throws Exception
    {
        final String loc = model.getLocList().get(0);

        RouteCommand imported = RouteCommand.fromJSON(new org.json.JSONObject("{\"type\":\"TYPE_LOCOMOTIVE_DIRECTION\","
            + "\"state\":{\"NAME\":" + org.json.JSONObject.quote(loc) + ",\"DIRECTION\":\"DIR_BACKWARD\",\"REVERSE\":\"false\"}}"));

        assertEquals(imported, RouteCommand.RouteCommandLocomotiveDirection(loc, DIR_BACKWARD), "a route file's"
            + " REVERSE=false did not import as a plain Backward step: " + imported);

        RouteCommand marked = RouteCommand.RouteCommandLocomotiveDirection(loc, DIR_BACKWARD);

        marked.getCommandConfig().put(RouteCommand.KEY_REVERSE, Boolean.toString(false));

        RouteCommand saved = (RouteCommand) throughTheDatabase(marked);

        assertTrue(saved.isLocomotiveDirection() && !saved.isLocomotiveReverse(), "the database's REVERSE=false read"
            + " as a reversal: " + saved);
    }

    /**
     * A route file holding a command this version does not know, as a newer TrainControl may write, is refused whole
     * with a message, and the routes already here stay as they were (FR-264).
     *
     * MUTATION: in `parseRoutesFromJson`, skip an entry whose `MarklinRoute.fromJSON` throws, and this fails.
     */
    @Test
    public void testAnUnknownCommandInARouteFileIsRefusedAndTheRoutesStay() throws Exception
    {
        final String name = "RT kept";

        assertTrue(model.newRoute(name, 8898, java.util.Arrays.asList(RouteCommand.RouteCommandStop()), 0,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null), "precondition: the route was not made");

        try
        {
            List<String> before = new ArrayList<>(model.getRouteList());

            String json = "{\"routes\":[{\"name\":\"RT newer\",\"id\":8899,\"auto\":false,\"commands\":"
                + "[{\"type\":\"TYPE_FROM_A_LATER_VERSION\",\"state\":{\"NAME\":\"x\"}}]}]}";

            try
            {
                model.importRoutes(json);

                fail("a route file with a command this version does not know was taken");
            }
            catch (IllegalArgumentException refused)
            {
                // RouteListPanel shows route.ui.errorFailedToImportRoutesCheckLog for it and logs this message
            }

            assertEquals(model.getRouteList(), before, "the refused import changed the routes already here");
            assertNull(model.getRoute("RT newer"), "the refused route was added anyway");
        }
        finally
        {
            model.deleteRoute(name);
        }
    }

    /**
     * Stop & Reverse Direction follows its locomotive as the other locomotive commands do (FR-264): renamed, the
     * command names the new name; deleted, the command goes, as it would turn nothing.
     *
     * MUTATION: leave `isLocomotiveReverse()` out of `Route.namesALocomotive` and this fails.
     */
    @Test
    public void testStopAndReverseDirectionFollowsItsLocomotive() throws Exception
    {
        final String name = "RT reverse follows";
        final String loc = "RT reversed loc";
        final String renamed = loc + " renamed";

        if (model.getLocByName(loc) == null) model.newMM2Locomotive(loc, 77);

        assertTrue(model.newRoute(name, 8896, new ArrayList<>(java.util.Arrays.asList(
            RouteCommand.locomotiveReverse(loc))), 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false,
            null), "precondition: the route was not made");

        try
        {
            assertTrue(model.renameLoc(loc, renamed), "precondition: the locomotive was not renamed");

            assertEquals(model.getRoute(name).getRoute().get(0).getName(), renamed, "the reversal still names the"
                + " locomotive's old name, so it would turn nothing");

            model.deleteLoc(renamed);

            assertTrue(model.getRoute(name).getRoute().isEmpty(), "deleting the locomotive left its reversal behind: "
                + model.getRoute(name).getRoute());
        }
        finally
        {
            model.deleteRoute(name);

            if (model.getLocByName(loc) != null) model.deleteLoc(loc);
            if (model.getLocByName(renamed) != null) model.deleteLoc(renamed);
        }
    }

    /** Whether the condition written as text holds on the model now. */
    private static boolean holds(String expression) throws Exception
    {
        return NodeExpression.fromTextRepresentation(expression, model).evaluate(model);
    }
}
