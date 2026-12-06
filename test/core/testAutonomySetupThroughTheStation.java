package core;

import examples.SimulatedStation;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.AutonomySetup;
import org.traincontrol.automationui.StationPreset;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;

/**
 * `MarklinControlStation.getAutonomySetup()` without a window (FR-327): the setup is read from the layout folder the
 * pages came from, written through the editor's session and saved as the editor saves.  Also the coverage claim:
 * every row Station Settings shows and every setting the Autonomy tab writes has a facade getter and setter, or is on
 * an explicit list of what waits.  The window door is `ui.testAutonomySetupInTheApp`; the facade alone is
 * `org.traincontrol.automationui.testAutonomySetup`.
 */
public class testAutonomySetupThroughTheStation
{
    private static final String TRAIN = "FR327 train";

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation station;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = null;

        try
        {
            sandbox = support.LayoutSandbox.open();
            station = support.TestStationAddress.withNoStation(() -> SimulatedStation.open());
            station.newMM2Locomotive(TRAIN, 61);
        }
        catch (Exception | Error e)
        {
            if (sandbox != null) sandbox.close();
            sandbox = null;
            throw e;
        }
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (station != null) station.deleteLoc(TRAIN);
        if (sandbox != null) sandbox.close();
    }

    /**
     * A script sets station rows and globals and saves; a setup read again from the folder has them all.
     *
     * MUTATION: in `AutonomySetup.save`, skip `session.save()` and the reload reads the old values.
     */
    @Test
    public void testWritesSurviveASaveAndAReload() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        AutonomySetup.Station c = setup.station("BottomMainC");

        c.setMaxTrainLength(30);
        c.setPriority(3);
        c.setSpeedPercent(80);
        c.setHome(TRAIN);
        c.setMayChoose(false);
        setup.station("BottomMainB").setPreset(StationPreset.TERMINUS);
        setup.setDefaultLocSpeed(40);
        setup.setPrioritizeAfterMinutes(2);
        setup.save();

        AutonomySetup again = station.getAutonomySetup();
        AutonomySetup.Station read = again.station("bottommainc");

        assertEquals(read.getMaxTrainLength(), 30);
        assertEquals(read.getPriority(), 3);
        assertEquals(read.getSpeedPercent(), 80);
        assertEquals(read.getHome(), TRAIN);
        assertFalse(read.getMayChoose());
        assertEquals(again.station("BottomMainB").getPreset(), StationPreset.TERMINUS);
        assertEquals(again.getDefaultLocSpeed(), 40);
        assertEquals(again.getPrioritizeAfterMinutes(), 2);
    }

    /**
     * A locomotive the database lacks is refused by name, and an unknown station likewise.
     *
     * MUTATION: in `MarklinControlStation.SetupHost.isLocomotive`, answer true and the unknown train is taken.
     */
    @Test
    public void testAnUnknownLocomotiveOrStationIsRefused() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();

        try
        {
            setup.station("BottomMainC").setHome("No such train");
            fail("an unknown locomotive was taken");
        }
        catch (IllegalArgumentException e)
        {
            assertEquals(e.getMessage(), I18n.f("route.ui.frameNoSuchLocomotive", "No such train"));
        }

        try
        {
            setup.station("Ashby");
            fail("an unknown station was found");
        }
        catch (IllegalArgumentException e)
        {
            assertEquals(e.getMessage(), I18n.f("autosetup.api.errorNoSuchStation", "Ashby"));
        }
    }

    /**
     * A bar on a side that is not one of the station's ways in is refused, as the editor offers no box for it.
     *
     * MUTATION: in `AutonomySetup.Station.setArrivalAllowed`, drop the ways-in refusal and the bar is refused as the
     * only way in.
     */
    @Test
    public void testABarOnASideThatIsNoWayInIsRefused() throws Exception
    {
        AutonomySetup.Station c = station.getAutonomySetup().station("BottomMainC");
        List<Side> ways = c.getArrivalSides();
        Side outside = null;

        for (Side side : Side.values()) if (!ways.contains(side)) outside = side;

        assertNotNull(outside, "precondition: BottomMainC has a side that is no way in");

        try
        {
            c.setArrivalAllowed(outside, false);
            fail("a bar on " + outside + " was taken; the ways in are " + ways);
        }
        catch (IllegalArgumentException e)
        {
            assertEquals(e.getMessage(), I18n.t("autosetup.ui.stationPicCannot"));
        }
    }

    /**
     * Guards added by address survive a save and a reload, the bare address as MM2 and the DCC one as DCC.
     *
     * MUTATION: in `AutonomySession.addGuard`, skip `setGuards` and the reload has neither guard.
     */
    @Test
    public void testAGuardSurvivesASaveAndAReload() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();

        setup.station("BottomMainB").addExitGuard(1888);
        setup.station("BottomMainB").addEntryGuard(1889, Accessory.accessoryDecoderType.DCC);
        setup.save();

        AutonomySetup.Station read = station.getAutonomySetup().station("BottomMainB");

        assertTrue(read.getExitGuards().contains("1888"), "the exit guard after a reload: " + read.getExitGuards());
        assertTrue(read.getEntryGuards().contains("1889 DCC"), "the entry guard after a reload: " + read.getEntryGuards());
    }

    /**
     * A guard comes off by its address, once; Clear empties the other list.
     *
     * MUTATION: in `AutonomySession.removeGuard`, match the very guard (`g -> g == guard`) and the address finds none.
     */
    @Test
    public void testAGuardComesOffByItsAddress() throws Exception
    {
        AutonomySetup.Station b = station.getAutonomySetup().station("BottomMainB");

        b.addExitGuard(1777);
        b.addEntryGuard(1778);

        assertTrue(b.removeExitGuard(1777), "the guard on 1777 was not removed");
        assertFalse(b.removeExitGuard(1777), "a second removal found a guard");
        assertFalse(b.getExitGuards().contains("1777"), "the guard is still listed: " + b.getExitGuards());
        b.clearEntryGuards();
        assertTrue(b.getEntryGuards().isEmpty(), "Clear left " + b.getEntryGuards());
    }

    /**
     * A guard on a switch's address is kept, and the guard window's warning is logged, as a script has no dialog (D381).
     *
     * MUTATION: in `AutonomySetup.Station.addGuard`, drop the log and no warning is logged.
     */
    @Test
    public void testAGuardOnASwitchsAddressIsKeptWithAWarning() throws Exception
    {
        LayoutDiagramComponent turnout = null;

        for (String page : station.getLayoutListByName())
        {
            for (LayoutDiagramComponent each : station.getLayout(page).getAll())
            {
                if (turnout == null && each.isSwitch() && each.getAddress() > 0) turnout = each;
            }
        }

        assertNotNull(turnout, "precondition: test_layout draws a switch");
        String label = new GuardSignal(turnout.getAddress(), turnout.getProtocol(), null).label();
        List<String> logged = new ArrayList<>();
        java.util.logging.Handler tap = support.LogTap.messagesInto(logged);
        java.util.logging.Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);

        try
        {
            AutonomySetup.Station b = station.getAutonomySetup().station("BottomMainB");
            b.addExitGuard(turnout.getAddress(), turnout.getProtocol());

            assertTrue(b.getExitGuards().contains(label), "the guard on the switch was not kept: " + b.getExitGuards());
            assertTrue(logged.contains(I18n.f("autosetup.ui.warnGuardIsASwitch", label)), "no warning in " + logged);
        }
        finally
        {
            java.util.logging.Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(tap);
        }
    }

    /** Each Station Settings row, by its label key or section mark, then the facade's getter and setter, and others. */
    private static final String[] ROWS = {
        "autosetup.ui.stationTurning getMayTurn setTurning",
        "stops getStops setStopsAndRunsThrough",
        "runsThrough getRunsThrough setStopsAndRunsThrough",
        "autosetup.ui.menuAutoDestination getMayChoose setMayChoose",
        "autosetup.ui.stationMaxLength getMaxTrainLength setMaxTrainLength",
        "autosetup.ui.menuArrivalsGroup getBarredArrivals setArrivalAllowed",
        "autosetup.ui.stationHome getHome setHome",
        "autosetup.ui.stationPriority getPriority setPriority",
        "autosetup.ui.stationSpeed getSpeedPercent setSpeedPercent",
        "autosetup.ui.stationWhich getWhichTrains setAllowedTrains",
        "autosetup.ui.stationUnavailable getUnavailableWhileOccupied setUnavailableWhileOccupied",
        "presets getPreset setPreset",
        "exitGuard getExitGuards addExitGuard removeExitGuard clearExitGuards",
        "entryGuard getEntryGuards addEntryGuard removeEntryGuard clearEntryGuards",
    };

    /** Rows that wait for FR-327 step 2 in 3.1.7. */
    private static final Set<String> LATER = new LinkedHashSet<>(Arrays.asList(
        "autosetup.ui.stationName", "autosetup.ui.stationDepart"));

    /** The Autonomy tab's settings that wait, by Layout setter. */
    private static final Set<String> LATER_ON_THE_TAB = new LinkedHashSet<>();

    /** What 3.1.7 adds, listed so it is visible rather than silently missing. */
    static final List<String> FOR_3_1_7 = Arrays.asList("configurations (create, rename, delete, import, export, active)",
        "Mass Assign and the bulk tools", "link names, portals and pairing", "captions", "page enable", "One-Way Run",
        "allow every path", "timetable editing", "pausing locomotives", "renaming a station", "run direction (Depart)");

    private static Set<String> named(Class<?> type)
    {
        Set<String> names = new LinkedHashSet<>();
        for (Method method : type.getMethods()) names.add(method.getName());
        return names;
    }

    private static String source(String path) throws Exception
    {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    /**
     * Every row Station Settings builds (its `rowOf`, `typedRow`, `numberRow` labels, `guardRow` and `section` marks, and
     * the preset buttons) and every Layout setter the Autonomy tab calls has a facade getter and setter, or is on a list
     * of what waits.  A source walk of the two windows plus reflection on the facade, so a new row fails here.
     *
     * MUTATION: rename `AutonomySetup.Station.setPriority` and this fails naming the priority row.
     */
    @Test
    public void testEverySettingTheEditorShowsHasAGetterAndASetter() throws Exception
    {
        String window = source("src/org/traincontrol/gui/autonomyeditor/StationSettingsWindow.java");
        Set<String> rows = new LinkedHashSet<>();
        Matcher labels = Pattern.compile("\\b(?:rowOf|typedRow|numberRow)\\(\"([\\w.]+)\"").matcher(window);
        while (labels.find()) rows.add(labels.group(1));
        Matcher marks = Pattern.compile("\\b(?:guardRow\\([^,]+,|section\\([^,]+, mark\\()\\s*\"(\\w+)\"").matcher(window);
        while (marks.find()) rows.add(marks.group(1));
        if (window.contains("StationPreset.values()")) rows.add("presets");

        assertTrue(rows.size() >= ROWS.length, "the walk found too few rows: " + rows);

        Map<String, String[]> pairs = new HashMap<>();
        for (String row : ROWS) pairs.put(row.split(" ")[0], row.split(" "));
        Set<String> station = named(AutonomySetup.Station.class);
        List<String> missing = new ArrayList<>();

        for (String row : rows)
        {
            if (LATER.contains(row)) continue;
            String[] pair = pairs.get(row);
            if (pair == null || !station.containsAll(Arrays.asList(pair).subList(1, pair.length))) missing.add(row);
        }

        String tab = source("src/org/traincontrol/gui/AutonomySettingsTab.java");
        Set<String> facade = named(AutonomySetup.class);
        Matcher setters = Pattern.compile("(?:getAutoLayout\\(\\)\\s*\\.|-> auto\\.|Layout::)set(\\w+)\\b").matcher(tab);
        int seen = 0;

        while (setters.find())
        {
            seen++;
            String name = setters.group(1).equals("MaxLocInactiveSeconds") ? "PrioritizeAfterMinutes" : setters.group(1);
            if (LATER_ON_THE_TAB.contains(name)) continue;
            boolean read = facade.contains("get" + name) || facade.contains("is" + name);
            if (!read || !facade.contains("set" + name)) missing.add("Autonomy tab: " + setters.group(1));
        }

        assertTrue(seen >= 12, "the walk found too few Autonomy tab settings: " + seen);
        assertTrue(facade.contains("isSimulate"), "Simulate is shown on the tab, read only");
        assertTrue(missing.isEmpty(), "no facade getter and setter for " + missing + "; add one, or list it as waiting");
        assertFalse(FOR_3_1_7.isEmpty());
    }
}
