package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Logger;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.marklin.MarklinControlStation;
import static org.traincontrol.marklin.MarklinControlStation.init;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;
import support.LayoutSandbox;
import support.LogTap;
import support.Settle;
import support.TestStation;

/**
 * An import of routes says that they arrive with their automatic firing off, and how to turn it on.  Every route read
 * from a file is disarmed (Adam: "they should not be armed. The user can choose to do this when they are ready."),
 * pinned in `testRoutes`.
 *
 * Runs only where the run has its own copy of the data: an import deletes every route the model holds before it adds
 * the file's, and in a run sharing `LocDB.data` that would be the operator's routes.  `one.sh` and `battery.sh` give
 * every run its own copy (`Util.DATA_DIR_PROPERTY`); anywhere else this skips.
 *
 * MUTATION: take the notice out of `importRoutes` and this fails.
 *
 * @author Adam
 */
public class testAnImportSaysItsRoutesAreOff
{
    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;

    private static final List<String> logged = Collections.synchronizedList(new ArrayList<>());
    private static Handler tap;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (System.getProperty(Util.DATA_DIR_PROPERTY) == null)
        {
            throw new SkipException("an import deletes every route in LocDB.data, so this runs only where the run has"
                + " its own copy of the data (one.sh, battery.sh)");
        }

        // BEFORE the model: `init` reads the machine-global layout preference (OB-111).
        sandbox = LayoutSandbox.open();

        model = TestStation.simulatedInDebug();

        tap = LogTap.everyMessageInto(logged);

        Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (tap != null) Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(tap);

            if (model != null) model.stop();
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    /** Two routes, one saved armed: both come in, and the log says they are off and where to turn them on. */
    @Test
    public void testAnImportSaysTheRoutesArriveOff() throws Exception
    {
        logged.clear();

        // The first one saved armed, as a 2.8.1 backup of a working railway holds it
        int added = model.importRoutes(fileOf(armed(route("REG-B3 probe 0", 9830, 293, 8870)),
            route("REG-B3 probe 1", 9831, 294, 8871)));

        assertEquals(added, 2, "precondition: the file's two routes were not both imported");

        String notice = I18n.f("route.infoImportedArriveDisarmed", 2, I18n.t("ui.main.bulkEnable"),
            I18n.t("route.ui.menuEnableAutoExecution"));

        assertTrue(logged.contains(notice), "an import of routes switched their automatic firing off - one of them"
            + " was saved armed - and said nothing about it: a train runs through the sensor that used to set a road"
            + " or cut the power before anybody knows (REG-B3).  Logged: " + logged);

        // AND NOTHING WAS ARMED ON THE WAY IN: a route built from a file that says "auto" started its sensor monitor,
        // which logs that the route is running, before being disarmed on the next line.
        assertFalse(logged.contains(I18n.f("route.running", "REG-B3 probe 0")), "the route saved armed logged that"
            + " it was running while it was imported, just before the notice that the routes arrive off: it was"
            + " built armed and disarmed afterwards (REG2-C6).  Logged: " + logged);
    }

    /**
     * Asked, the import turns automatic firing back on for the routes the file saved with it on, and only those (Adam:
     * "save the state in the file on export, and ask the user on import.  if they want them armed, arm them.
     * otherwise, don't.").
     *
     * MUTATION: ignore the answer, or arm every route, and this fails.
     */
    @Test(dependsOnMethods = "testAnImportSaysTheRoutesArriveOff")
    public void testAnImportArmsWhatWasSavedArmedWhenAsked() throws Exception
    {
        String file = fileOf(armed(route("REG2-C7 probe 0", 9840, 303, 8880)),
            route("REG2-C7 probe 1", 9841, 304, 8881));

        assertEquals(model.routesSavedArmed(file), Collections.singletonList("REG2-C7 probe 0"), "the routes the file"
            + " saved armed are not the one it saved armed");

        logged.clear();

        int added = model.importRoutes(file, true);

        assertEquals(added, 2, "precondition: the file's two routes were not both imported");

        assertTrue(model.getRoute("REG2-C7 probe 0").isEnabled(), "asked to, the import did not turn automatic firing"
            + " back on for the route the file saved with it on (REG2-C7)");

        assertFalse(model.getRoute("REG2-C7 probe 1").isEnabled(), "the import turned automatic firing on for a route"
            + " the file saved with it off");

        // AND IT IS WATCHING ITS SENSOR, as a route armed by hand is - the monitor says so when it starts.
        Settle.until(() -> logged.contains(I18n.f("route.running", "REG2-C7 probe 0")), 3000);

        assertTrue(logged.contains(I18n.f("route.running", "REG2-C7 probe 0")), "the route turned back on is not"
            + " watching its sensor.  Logged: " + logged);

        // NOT ASKED, NOTHING IS ARMED: the rule stands for a No.
        model.importRoutes(file, false);

        assertFalse(model.getRoute("REG2-C7 probe 0").isEnabled(), "answered No, the import still turned automatic"
            + " firing on");
    }

    /**
     * An import keeps autonomy's choice of routes to activate for each route that comes back under its id and name, so
     * the next start leaves it on; one that is gone, or whose number another route took, is out of it (OB-807).
     *
     * MUTATION: take `restoreRouteActivation` out of `importRoutes`, or restore whatever holds the id, and this fails.
     */
    @Test
    public void testAnImportKeepsTheRoutesAutonomyActivates() throws Exception
    {
        JSONObject stays = armed(route("OB-807 stays", 9870, 305, 8882));
        JSONObject unchosen = armed(route("OB-807 not chosen", 9873, 308, 8885));

        assertEquals(model.importRoutes(fileOf(stays, armed(route("OB-807 renumbered", 9871, 306, 8883)),
            armed(route("OB-807 goes", 9872, 307, 8884)), unchosen), true), 4, "precondition: four routes to replace");

        Layout layout = model.getAutoLayout();
        boolean activates = layout.isActivateRoutes();

        try
        {
            layout.setActivateRoutes(true);
            layout.setActivateRouteIDs(Arrays.asList(9870, 9871, 9872));

            assertEquals(model.importRoutes(fileOf(stays, armed(route("OB-807 another", 9871, 306, 8883)), unchosen),
                true), 3, "precondition: the file's three routes were not all imported");

            assertEquals(layout.getActivateRouteIDs(), Collections.singletonList(9870), "after an import, the routes"
                + " autonomy activates are not the chosen ones that came back under their id and name");

            // What a start of autonomy does to every route
            model.applyAutonomyRouteActivations();

            assertTrue(model.getRoute("OB-807 stays").isEnabled(), "the start after an import switched off a route"
                + " chosen for autonomy, though the import brought it back and was told to turn it on");
            assertFalse(model.getRoute("OB-807 not chosen").isEnabled(), "a route not chosen for autonomy stayed on");
        }
        finally
        {
            layout.setActivateRoutes(activates);
            layout.setActivateRouteIDs(new ArrayList<>());
            for (MarklinRoute r : model.getRoutes()) r.disable();
        }
    }

    /**
     * A routes file that names one route twice is refused whole, before anything is deleted (OB-253): a hand-edited or
     * merged file lost the second of two routes sharing an id or a name, and every route it replaced was already gone.
     *
     * MUTATION: delete before looking for a repeat, and this fails.
     */
    @Test
    public void testAFileThatNamesARouteTwiceIsRefusedWhole() throws Exception
    {
        assertEquals(model.importRoutes(fileOf(route("OB-253 kept 0", 9840, 295, 0),
            route("OB-253 kept 1", 9841, 296, 0))), 2, "precondition: the two routes to keep were not imported");

        // ONE NAME, two ids: a file merged by hand from two exports
        String twice = fileOf(route("OB-253 twice", 9850, 297, 0), route("OB-253 twice", 9851, 298, 0));

        boolean refused = false;

        try
        {
            model.importRoutes(twice);
        }
        catch (RuntimeException expected)
        {
            refused = true;
        }

        assertTrue(model.getRoute("OB-253 kept 0") != null && model.getRoute("OB-253 kept 1") != null, "a routes file"
            + " naming one route twice deleted the routes that were there - and the second of the two was turned away as"
            + " well (OB-253)");

        assertTrue(refused, "a routes file naming one route twice was imported without a word: the second was turned"
            + " away, and nothing said why");
    }

    /**
     * The refusal of a file naming a route twice says what repeats: the name, the number, or a route with no name.
     *
     * MUTATION: name both again, and this fails.
     */
    @Test
    public void testTheRefusalSaysWhatRepeats() throws Exception
    {
        assertEquals(refusalOf(route("C2 one", 9860, 299, 0), route("C2 one", 9861, 299, 0)),
            I18n.f("route.errorImportNamesARouteTwice", "C2 one"), "two routes named one way, numbered two ways");

        assertEquals(refusalOf(route("C2 first", 9862, 299, 0), route("C2 second", 9862, 299, 0)),
            I18n.f("route.errorImportNumbersARouteTwice", "9862"), "two routes numbered one way, named two ways");

        assertEquals(refusalOf(route("", 9863, 299, 0), route("  ", 9864, 299, 0)),
            I18n.t("route.errorImportTwoRoutesWithNoName"), "two routes with no name");
    }

    /** A route as an export writes it, turning one accessory, its sensor 0 for none. */
    private static JSONObject route(String name, int id, int address, int sensor) throws Exception
    {
        List<RouteCommand> commands = new ArrayList<>();
        commands.add(RouteCommand.RouteCommandAccessory(address, Accessory.accessoryDecoderType.MM2, true));

        return new MarklinRoute(model, name, id, commands, sensor, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false,
            null).toJSON().put("auto", false);
    }

    /** The same route, saved with its automatic firing on. */
    private static JSONObject armed(JSONObject route) throws Exception
    {
        return route.put("auto", true);
    }

    /** A routes file holding these. */
    private static String fileOf(JSONObject... routes) throws Exception
    {
        return new JSONObject().put("routes", new JSONArray(Arrays.asList(routes))).toString();
    }

    /** What the import says when it refuses a file of these routes, or null where it imports it. */
    private static String refusalOf(JSONObject... routes) throws Exception
    {
        try
        {
            model.importRoutes(fileOf(routes));

            return null;
        }
        catch (RuntimeException refused)
        {
            return refused.getMessage();
        }
    }
}
