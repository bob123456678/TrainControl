package core;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.NodeExpression;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;
import support.Reflect;
import support.SourceOf;
import static org.traincontrol.marklin.MarklinControlStation.init;

/**
 * A route with an emergency stop has no other commands - Adam: *"if a route has emergency stop, it cannot have any
 * other types of commands.  Reject it from being created or imported as such.  This will keep a clean separation."*
 * Asked what should become of his own route that has both, *"Auto Emergency Stop Bottom Secondary"*, which throws
 * switch 39 and then cuts the power: *"Split it automatically."*
 *
 * So a route that mixes them - loaded from the database, or read from a file - is split: it keeps its name, its sensor,
 * its conditions and whether it is armed, and fires a new stop-only route in its stop's place.  No door creates one:
 * the model refuses it, and the route editor will not save it (`ui.testCommandTableMarks`).  The route it becomes cuts
 * the power through the stop route, so it is still never asked about (`ui.testARouteOverATrainAtItsDoors`).
 *
 * **Runs only where the run has its own copy of the data**, as `testAnImportSaysItsRoutesAreOff` does: an import deletes
 * every route the model holds before it adds the file's.
 *
 * MUTATION: leave a mixed route as it came, from either door, or let the model make one, and this fails.
 *
 * @author Adam
 */
public class testAStopRouteStandsAlone
{
    private static final String HIS = "Auto Emergency Stop Bottom Secondary";

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (System.getProperty(Util.DATA_DIR_PROPERTY) == null)
        {
            throw new SkipException("an import deletes every route in LocDB.data, so this runs only where the run has"
                + " its own copy of the data (one.sh, battery.sh)");
        }

        // BEFORE the model: `init` reads the machine-global layout preference (OB-111).
        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulatedInDebug();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (sandbox != null) sandbox.close();
    }

    /**
     * His own routes file, from the frozen copy of his railway, read back through Routes > Import's door: his mixed
     * route is split, armed as the file saved it, and the import names what it split.
     */
    @Test
    public void testAnImportSplitsARouteThatMixesAStop() throws Exception
    {
        JSONObject file = hisRoutesFile();

        JSONArray routes = file.getJSONArray("routes");

        JSONObject his = hisRouteIn(file);

        // SAVED ARMED, so the split is seen to keep a route armed as the file saved it
        his.put("auto", true);

        int s88 = his.getInt("s88");

        model.importRoutes(file.toString(), true);

        String stop = I18n.f("route.stopRouteSplitName", HIS);

        assertTheSplit(HIS, stop, s88, true, 1);

        assertEquals(model.getRoutes().size(), routes.length() + 1, "the import did not add the one stop-only route it"
            + " split out of " + HIS);

        List<String[]> split = call("getRoutesSplitByLastImport");

        assertTrue(split.stream().anyMatch(pair -> HIS.equals(pair[0]) && stop.equals(pair[1])), "the import does not say"
            + " it split " + HIS);
    }

    /**
     * A route saved before the rule, loaded from the database - as the model's start-up restores each route - is split
     * by the step the start-up takes after its restore, and keeps the order of its commands.
     */
    @Test
    public void testALoadSplitsARouteThatMixesAStop() throws Exception
    {
        final String name = "SA loaded";

        if (!model.isFeedbackSet("48451")) model.newFeedback(48451, null);

        try
        {
            List<RouteCommand> mixed = new ArrayList<>();

            mixed.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

            // A STOP WITH A WAIT AFTER IT, which holds back the command after it
            RouteCommand stop = RouteCommand.RouteCommandStop();

            stop.setDelay(700);

            mixed.add(stop);
            mixed.add(RouteCommand.RouteCommandAccessory(40, Accessory.accessoryDecoderType.MM2, false));

            List<RouteCommand> held = new ArrayList<>();

            held.add(RouteCommand.RouteCommandAccessory(12, Accessory.accessoryDecoderType.MM2, false));

            NodeExpression conditions = NodeExpression.fromList(held);

            // The door the start-up restores each saved route through
            assertTrue(model.newRoute(name, 84951, mixed, 48451, MarklinRoute.s88Triggers.OCCUPIED_THEN_CLEAR, true,
                conditions), "precondition: the route could not be restored");

            model.getRoute(name).setLocked(true);

            String conditionsBefore = conditions.toJSON().toString();

            call("splitRoutesThatMixAStop");

            assertTheSplit(name, I18n.f("route.stopRouteSplitName", name), 48451, true, 1);

            // AND WHAT ELSE IT SAYS IT KEEPS: the id its tiles are bound by, the trigger, the conditions, the lock
            MarklinRoute kept = model.getRoute(name);

            assertEquals(kept.getId(), 84951, "the split changed the route's id, which its tiles are bound by");

            assertEquals(kept.getTriggerType(), MarklinRoute.s88Triggers.OCCUPIED_THEN_CLEAR, "the split changed the"
                + " route's trigger");

            assertEquals(kept.getConditions().toJSON().toString(), conditionsBefore, "the split changed the route's"
                + " conditions");

            assertTrue(kept.isLocked(), "the split unlocked the route");

            assertEquals(kept.getRoute().get(1).getDelay(), 700, "the stop's wait did not move to the command that fires"
                + " the stop route in its place, so the command after it no longer waits (RLA5-C4)");

            assertEquals(model.getRoute(name).getRoute().size(), 3, "the split did not keep the route's other commands");

            assertEquals(model.getRoute(name).getRoute().get(2).getAddress(), 40, "the split did not keep the order of"
                + " the route's commands: the one after the stop is not last");

            // AND THE START-UP TAKES THAT STEP, after every saved route is restored
            String source = SourceOf.declaration("public MarklinControlStation(NetworkProxy network, View view,"
                + " boolean autoPowerOn, boolean debug, boolean simulate)");

            int restored = source.indexOf("this.restoreState(Util.dataPath(MarklinControlStation.DATA_FILE_NAME))");
            int splitAt = source.indexOf("this.splitRoutesThatMixAStop();", restored);
            int said = source.indexOf("this.logf(\"log.restored\");", restored);

            assertTrue(restored > 0 && splitAt > restored && splitAt < said, "the start-up does not split a route that"
                + " mixes an emergency stop with other commands, after it restores the saved routes");
        }
        finally
        {
            for (String each : new String[] {name, I18n.f("route.stopRouteSplitName", name)})
            {
                if (model.getRoute(each) != null)
                {
                    model.getRoute(each).disable();
                    model.deleteRoute(each);
                }
            }
        }
    }

    /**
     * The stop route a split makes is numbered as a route made in the editor is - from 1000 up - so a Central Station
     * sync, which numbers its own routes below, cannot replace it and take the power cut out of the route that fires
     * it.  Read from a file whose one route is numbered below 1000.
     */
    @Test
    public void testTheStopRouteIsNumberedAsAUsersRouteIs() throws Exception
    {
        JSONObject file = hisRoutesFile();

        JSONObject his = hisRouteIn(file);

        // HIS ROUTE ALONE, NUMBERED LOW
        his.put("id", 7);

        file.put("routes", new JSONArray().put(his));

        model.importRoutes(file.toString(), false);

        MarklinRoute alone = model.getRoute(I18n.f("route.stopRouteSplitName", HIS));

        assertNotNull(alone, "precondition: " + HIS + " was not split");

        assertTrue(MarklinControlStation.isLocalRouteId(alone.getId()), "the split numbered its stop route " + alone.getId() + ", among the numbers"
            + " a Central Station sync replaces its own routes by (RLU5-B1)");
    }

    /**
     * A routes file can number a route 2147483647, the largest int: the stop route its split makes and the next route
     * made by hand still take free numbers of the user's own, not one past it, which wraps to a station's (OB-605).
     *
     * MUTATION: number either new route one past the highest, as before OB-605, and this fails.
     */
    @Test
    public void testTheLargestRouteNumberLeavesNewRoutesTheUsersOwn() throws Exception
    {
        List<RouteCommand> plain = new ArrayList<>();

        plain.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

        JSONObject file = hisRoutesFile();

        JSONObject his = hisRouteIn(file);

        his.put("id", Integer.MAX_VALUE);

        file.put("routes", new JSONArray().put(his).put(new MarklinRoute(model, "SA one thousand", 1000, plain, 0,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null).toJSON()));

        model.importRoutes(file.toString(), false);

        assertEquals(model.getRoute(HIS).getId(), Integer.MAX_VALUE, "precondition: the import renumbered " + HIS);
        assertEquals(model.getRoute("SA one thousand").getId(), 1000, "precondition: the import renumbered route 1000");

        MarklinRoute alone = model.getRoute(I18n.f("route.stopRouteSplitName", HIS));

        assertNotNull(alone, HIS + ", numbered 2147483647, was not split: its stop route found no free number");

        assertTrue(MarklinControlStation.isLocalRouteId(alone.getId()) && alone.getId() != 1000
            && alone.getId() != Integer.MAX_VALUE, "the split numbered its stop route " + alone.getId());

        try
        {
            assertTrue(model.newRoute("SA made after", plain, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false,
                null), "precondition: a route of one switch could not be created");

            int made = model.getRoute("SA made after").getId();

            assertTrue(MarklinControlStation.isLocalRouteId(made), "a route made by hand after one numbered 2147483647"
                + " was numbered " + made + ", among the numbers a Central Station sync replaces its own routes by");

            assertTrue(made != 1000 && made != Integer.MAX_VALUE && made != alone.getId(), "a route made by hand took"
                + " number " + made + ", already in use");
        }
        finally
        {
            if (model.getRoute("SA made after") != null) model.deleteRoute("SA made after");
        }
    }

    /**
     * A routes file can number a route, or its sensor, -2147483648, whose absolute value is no int: the route still
     * arrives as one of the user's own, with a sensor, and the next route made by hand takes a free number (OB-605).
     *
     * MUTATION: read the file's id as `Math.abs(getInt("id"))`, as before, and this fails.
     */
    @Test
    public void testTheMostNegativeRouteNumberArrivesAsTheUsersOwn() throws Exception
    {
        List<RouteCommand> plain = new ArrayList<>();

        plain.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

        JSONObject lowest = new MarklinRoute(model, "SA lowest", 1, plain, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            false, null).toJSON().put("id", Integer.MIN_VALUE).put("s88", Integer.MIN_VALUE).put("auto", true);

        String file = new JSONObject().put("routes", new JSONArray().put(lowest).put(new MarklinRoute(model,
            "SA one thousand", 1000, plain, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null).toJSON()))
            .toString();

        model.importRoutes(file, false);

        MarklinRoute imported = model.getRoute("SA lowest");

        assertTrue(MarklinControlStation.isLocalRouteId(imported.getId()), "a route numbered -2147483648 was imported as"
            + " number " + imported.getId() + ", among the numbers a Central Station sync replaces its own routes by");

        assertTrue(imported.hasS88() && model.routesSavedArmed(file).contains("SA lowest"), "a route on sensor"
            + " -2147483648 was imported on sensor " + imported.getS88() + ", or Import does not offer to arm it");

        try
        {
            assertTrue(model.newRoute("SA made after", plain, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false,
                null), "precondition: a route of one switch could not be created");

            int made = model.getRoute("SA made after").getId();

            assertTrue(MarklinControlStation.isLocalRouteId(made) && made != 1000 && made != imported.getId(), "a route"
                + " made by hand after one numbered -2147483648 was numbered " + made);
        }
        finally
        {
            if (model.getRoute("SA made after") != null) model.deleteRoute("SA made after");
        }
    }

    /**
     * The export of a model that met OB-605 holds both 2147483647 and the -2147483648 made after it, which reads as
     * 2147483647: it imports whole, the latter on a free number of the user's own, and the next new route takes another.
     *
     * MUTATION: drop importRoutes' renumbering of -2147483648 and the file is refused as numbering a route twice.
     */
    @Test
    public void testAnExportHoldingBothEndsOfTheRangeImportsWhole() throws Exception
    {
        List<RouteCommand> plain = new ArrayList<>();

        plain.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

        JSONArray routes = new JSONArray();

        for (Object[] each : new Object[][] {{"SA one thousand", 1000}, {"SA highest", Integer.MAX_VALUE},
            {"SA wrapped", Integer.MIN_VALUE}})
        {
            routes.put(new MarklinRoute(model, (String) each[0], 1, plain, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
                false, null).toJSON().put("id", (int) each[1]));
        }

        model.importRoutes(new JSONObject().put("routes", routes).toString(), false);

        assertEquals(model.getRoute("SA one thousand").getId(), 1000, "the import renumbered route 1000");
        assertEquals(model.getRoute("SA highest").getId(), Integer.MAX_VALUE, "the import renumbered route 2147483647");

        int wrapped = model.getRoute("SA wrapped").getId();

        assertTrue(MarklinControlStation.isLocalRouteId(wrapped) && wrapped != 1000 && wrapped != Integer.MAX_VALUE,
            "a route numbered -2147483648 beside one numbered 2147483647 was imported as number " + wrapped);

        try
        {
            assertTrue(model.newRoute("SA made after", plain, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false,
                null), "precondition: a route of one switch could not be created");

            int made = model.getRoute("SA made after").getId();

            assertTrue(MarklinControlStation.isLocalRouteId(made) && made != 1000 && made != Integer.MAX_VALUE
                && made != wrapped, "a route made by hand after the import was numbered " + made);
        }
        finally
        {
            if (model.getRoute("SA made after") != null) model.deleteRoute("SA made after");
        }
    }

    /**
     * A route that reaches a split route by two paths - the longer listed first - still counts as cutting the power:
     * the walk must remember the path walked, not every route asked, or Cancel at the human doors called off the cut.
     *
     * MUTATION: remember every route asked rather than the path walked, and this fails.
     */
    @Test
    public void testAStopReachedByTwoPathsIsCounted() throws Exception
    {
        String stop = "SA two - the stop";
        String split = "SA two - split";
        String longer = "SA two - the longer way";
        String both = "SA two - both ways";

        try
        {
            List<RouteCommand> alone = new ArrayList<>();
            alone.add(RouteCommand.RouteCommandStop());

            List<RouteCommand> firesTheStop = new ArrayList<>();
            firesTheStop.add(RouteCommand.RouteCommandRoute(stop));

            List<RouteCommand> firesTheSplit = new ArrayList<>();
            firesTheSplit.add(RouteCommand.RouteCommandRoute(split));

            List<RouteCommand> twoWays = new ArrayList<>();
            twoWays.add(RouteCommand.RouteCommandRoute(longer));
            twoWays.add(RouteCommand.RouteCommandRoute(split));

            assertTrue(model.newRoute(new MarklinRoute(model, stop, 84961, alone, 0,
                MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null)), "precondition: the stop route was not added");
            assertTrue(model.newRoute(new MarklinRoute(model, split, 84962, firesTheStop, 0,
                MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null)), "precondition: the split route was not added");
            assertTrue(model.newRoute(new MarklinRoute(model, longer, 84963, firesTheSplit, 0,
                MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null)), "precondition: the longer way was not added");
            assertTrue(model.newRoute(new MarklinRoute(model, both, 84964, twoWays, 0,
                MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null)), "precondition: the route was not added");

            assertTrue(model.getRoute(both).hasEmergencyStop(), "a route that fires the split route directly, after a"
                + " longer way to it, is not counted as cutting the power - so it is asked about, and Cancel calls the power"
                + " cut off (RLV6-C2)");
        }
        finally
        {
            for (String each : new String[] {both, longer, split, stop})
            {
                if (model.getRoute(each) != null) model.deleteRoute(each);
            }
        }
    }

    /** Neither creating nor editing a route puts an emergency stop among other commands; a stop on its own is made. */
    @Test
    public void testNoDoorCreatesARouteThatMixesAStop() throws Exception
    {
        List<RouteCommand> mixed = new ArrayList<>();

        mixed.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));
        mixed.add(RouteCommand.RouteCommandStop());

        List<RouteCommand> plain = new ArrayList<>();

        plain.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

        List<RouteCommand> alone = new ArrayList<>();

        alone.add(RouteCommand.RouteCommandStop());

        try
        {
            assertFalse(model.newRoute("SA made", mixed, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
                "a route with an emergency stop among other commands was created");

            assertNull(model.getRoute("SA made"), "a route refused is in the route list");

            assertTrue(model.newRoute("SA plain", plain, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
                "precondition: a route of one switch could not be created");

            assertFalse(model.editRoute("SA plain", "SA plain", mixed, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
                false, null), "a route was edited into an emergency stop among other commands");

            assertEquals(model.getRoute("SA plain").getRoute().size(), 1, "the refused edit changed the route");

            assertTrue(model.newRoute("SA alone", alone, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
                "CONTROL: a route of an emergency stop alone could not be created");
        }
        finally
        {
            for (String each : new String[] {"SA made", "SA plain", "SA alone"})
            {
                if (model.getRoute(each) != null) model.deleteRoute(each);
            }
        }
    }

    /** The routes file of his frozen railway, read as the Import door reads it. */
    private static JSONObject hisRoutesFile() throws Exception
    {
        return new JSONObject(new String(java.nio.file.Files.readAllBytes(new java.io.File(
            support.Scenario.folderFor("live-snapshot"), "config/gleisbilder/routes.json").toPath()),
            java.nio.charset.StandardCharsets.UTF_8));
    }

    /** His mixed route in a routes file; the claim fails when the file has none. */
    private static JSONObject hisRouteIn(JSONObject file)
    {
        JSONArray routes = file.getJSONArray("routes");

        JSONObject his = null;

        for (int i = 0; i < routes.length(); i++)
        {
            if (HIS.equals(routes.getJSONObject(i).optString("name"))) his = routes.getJSONObject(i);
        }

        assertNotNull(his, "precondition: his routes file has no " + HIS);

        return his;
    }

    /**
     * The split: the stop alone in its own route, fired by nothing but the route it came from; that route without a stop,
     * firing the stop route in its place, armed as it was, on its own sensor, and still never asked about.
     */
    private static void assertTheSplit(String name, String stop, int s88, boolean armed, int firedAt)
    {
        MarklinRoute parent = model.getRoute(name);
        MarklinRoute alone = model.getRoute(stop);

        assertNotNull(parent, name + " is gone");

        assertNotNull(alone, name + ", which mixes an emergency stop with other commands, was not split: no route " + stop);

        assertEquals(alone.getRoute().size(), 1, "the stop-only route " + stop + " has other commands");
        assertTrue(alone.getRoute().get(0).isStop(), "the stop-only route " + stop + " has no emergency stop");
        assertFalse(alone.isEnabled(), "the stop-only route " + stop + " is armed on a sensor of its own");

        assertFalse(parent.getRoute().stream().anyMatch(command -> command.isStop()), name + " still has its emergency"
            + " stop among its other commands");

        RouteCommand fires = parent.getRoute().get(firedAt);

        assertTrue(fires.isRoute() && stop.equals(fires.getName()), name + " does not fire " + stop + " where its stop"
            + " stood: " + parent.getRoute());

        assertEquals(parent.getS88(), s88, "the split moved " + name + " off its sensor");
        assertEquals(parent.isEnabled(), armed, "the split changed whether " + name + " is armed");

        assertTrue(parent.hasEmergencyStop(), name + " cuts the power through " + stop + " and is not counted as a route"
            + " that does - so it would be asked about, where Adam's ruling of 2026-09-01 says a stop never is");
    }

    @SuppressWarnings("unchecked")
    private static <T> T call(String method) throws Exception
    {
        try
        {
            return (T) MarklinControlStation.class.getMethod(method).invoke(model);
        }
        catch (NoSuchMethodException none)
        {
            throw new AssertionError("the model has no " + method + ": nothing splits a route that mixes an emergency"
                + " stop with other commands", none);
        }
    }

    /**
     * A route's emergency stop is sent whatever the model believes about the power: the flag is only the last GO or
     * STOP echo, so one lost GO would leave a stop route cutting nothing.  behaviour/routes.md 7a: the flag decides
     * only whether the notice is shown.
     *
     * MUTATION: send the stop only while the power flag reads on, and this fails.
     */
    @Test
    public void testARoutesStopIsSentWhenThePowerAlreadyReadsOff() throws Exception
    {
        // THE MODEL BELIEVES THE POWER IS OFF - the last echo it heard was a STOP - whatever the track is doing
        java.lang.reflect.Field power = Reflect.field(MarklinControlStation.class, "powerState");

        final boolean powerWas = power.getBoolean(model);

        power.setBoolean(model, false);

        assertFalse(model.getPowerState(), "precondition: the power flag did not go down");

        final List<String> sent = java.util.Collections.synchronizedList(new ArrayList<>());

        model.setSentMessageObserver(m ->
        {
            if (m == null || m.getCommand() == null || m.getCommand() != org.traincontrol.marklin.udp.CS2Message.CMD_SYSTEM)
            {
                return;
            }

            byte[] data = m.getData();

            if (data != null && data.length > 4 && data[4] == org.traincontrol.marklin.udp.CS2Message.CMD_SYSSUB_STOP)
            {
                sent.add("STOP");
            }
        });

        try
        {
            List<RouteCommand> commands = new ArrayList<>();

            commands.add(RouteCommand.RouteCommandStop());

            MarklinRoute route = new MarklinRoute(model, "RSA-C4 stop probe", 9811, commands, 0,
                MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

            route.execRoute(false);

            // `execRoute` runs on a thread of its own
            for (int waited = 0; waited < 60 && sent.isEmpty(); waited++) Thread.sleep(50);

            assertFalse(sent.isEmpty(), "a route's emergency stop was not sent because the model believed the power was"
                + " already off - a belief that is only the last echo heard (RSA-C4)");
        }
        finally
        {
            model.setSentMessageObserver(null);

            power.setBoolean(model, powerWas);
        }
    }

    /**
     * The latency cut-off cuts the power whatever the model believes about it, as a route's stop does: the flag is only
     * the last echo heard.
     *
     * MUTATION: send the latency cut-off's stop only while the power flag reads on, and this fails.
     */
    @Test
    public void testTheLatencyCutOffIsSentWhateverThePowerFlagSays() throws Exception
    {
        String body = SourceOf.declaration("private void checkAutoLayoutLatency(");

        int stop = body.indexOf("this.model.stop();");

        assertTrue(stop > 0, "the latency cut-off no longer cuts the power");

        assertFalse(body.substring(0, stop).contains("getPowerState()) {")
            || body.substring(0, stop).replaceAll("\\s+", " ").contains("if (model.getPowerState()) {"),
            "the latency cut-off cuts the power only while the model believes it is on - the last echo heard (RSA2-C6)");
    }
}
