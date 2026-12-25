package org.traincontrol.automationui;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.util.I18n;
import static org.testng.Assert.*;

/**
 * `AutonomySetup` on its own (FR-327): a session over an empty temporary folder and a stub `Host`.  The station and
 * window doors are in `core.testAutonomySetupThroughTheStation` and `ui.testAutonomySetupInTheApp`.
 */
public class testAutonomySetup
{
    /** A Host whose answers each claim sets. */
    private static final class Stub implements AutonomySetup.Host
    {
        String editing;
        boolean running;
        String atomicRefused;
        int saves;
        int folds;
        int writes;
        boolean insideWrite;
        String runs;
        boolean window;
        final Set<String> lifted = new HashSet<>();
        final java.util.List<String> told = new java.util.ArrayList<>();
        final Set<String> locomotives = new HashSet<>(Arrays.asList("BR 111"));

        @Override
        public String whyAnEditHoldsTheSetup()
        {
            return editing;
        }

        @Override
        public boolean running()
        {
            return running;
        }

        @Override
        public String whyNonAtomicRoutesAreRefused()
        {
            return atomicRefused;
        }

        @Override
        public boolean isLocomotive(String name)
        {
            return locomotives.contains(name);
        }

        @Override
        public boolean simulating()
        {
            return true;
        }

        @Override
        public void foldTheRailway()
        {
            folds++;
        }

        @Override
        public void saved(Set<String> placementsEdited)
        {
            saves++;
            lifted.addAll(placementsEdited);
        }

        @Override
        public org.traincontrol.model.ViewListener model()
        {
            return null;
        }

        @Override
        public String runningConfiguration()
        {
            return runs;
        }

        @Override
        public void configurationRenamed(String from, String to)
        {
            told.add("renamed " + from + " " + to);
        }

        @Override
        public void configurationDeleted()
        {
            told.add("deleted");
        }

        @Override
        public boolean load(String name, boolean imported)
        {
            told.add((imported ? "loaded import " : "loaded ") + name);
            return window;
        }

        @Override
        public <T> T write(java.util.function.Supplier<T> task)
        {
            writes++;
            insideWrite = true;
            try
            {
                return task.get();
            }
            finally
            {
                insideWrite = false;
            }
        }
    }

    private File folder;
    private AutonomySession session;
    private Stub host;
    private AutonomySetup setup;
    private final TileKey ashby = new TileKey("P", 1, 1);

    @BeforeMethod
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("fr327").toFile();
        folder.deleteOnExit();
        session = new AutonomySession(folder);
        // Ashby's square is there, or a save drops its train (OB-764)
        LayoutDiagram page = new LayoutDiagram("P", 4, 3, null, null);
        page.setPageId("1");
        page.addComponent(componentType.FEEDBACK, 1, 1, 0, 0, 9, 9, accessoryDecoderType.MM2, null);
        session.open(Collections.singletonList(page));
        session.initialize("Main");
        session.getStore().setPointName(ashby, "Ashby");
        host = new Stub();
        setup = AutonomySetup.over(() -> session, host);
    }

    private static void refused(Runnable write, Class<? extends RuntimeException> type, String message)
    {
        try
        {
            write.run();
            fail("not refused: " + message);
        }
        catch (RuntimeException e)
        {
            assertTrue(type.isInstance(e), "refused as " + e.getClass().getSimpleName() + ": " + e.getMessage());
            assertEquals(e.getMessage(), message);
        }
    }

    /**
     * A program's write is told to the window at its save: it marks the setup unsaved and counts no edit, so a question
     * the editor has open meanwhile announces nothing when it is canceled (FR-345).
     *
     * MUTATION: in `answer`, leave the count where the write took it, and this fails.
     */
    @Test
    public void testAProgramsWriteIsNoEditOfTheEditors() throws Exception
    {
        assertFalse(session.isDirty(), "precondition: the setup starts unsaved");
        long before = session.changesSoFar();

        setup.station("Ashby").setPriority(3);
        setup.station("Ashby").setName("Alford");

        assertTrue(session.isDirty(), "precondition: the program wrote nothing");
        assertEquals(session.changesSoFar(), before, "a program's write counts as an edit of the editor's");
    }

    /**
     * A station is found by its name trimmed, case ignored; an unknown one is refused by name, and two squares of one
     * name are refused naming both, so a script never picks one by chance.
     *
     * MUTATION: in `AutonomySetup.find`, drop the throw for a second match and the two-squares case passes silently.
     */
    @Test
    public void testAStationIsFoundByItsOneName()
    {
        assertEquals(setup.station("  ashby ").getName(), "Ashby");
        assertEquals(setup.getStationNames(), Collections.singletonList("Ashby"));

        refused(() -> setup.station("Nowhere"), IllegalArgumentException.class,
            I18n.f("autosetup.api.errorNoSuchStation", "Nowhere"));

        session.getStore().setPointName(new TileKey("Q", 2, 3), "ASHBY");

        refused(() -> setup.station("Ashby"), IllegalArgumentException.class,
            I18n.f("autosetup.api.errorTwoStationsOneName", "Ashby", "P 1,1", "Q 2,3"));
    }

    /**
     * Every write, and save, is refused with the editor's sentence while the editor is open or a run holds the setup;
     * reading works in both, and nothing is written (D373 A).
     *
     * MUTATION: in `AutonomySetup.editable`, drop the running check and the writes during a run go through.
     */
    @Test
    public void testWritesWaitForTheEditorAndForARun()
    {
        setup.station("Ashby").setMaxTrainLength(12);
        setup.setDefaultLocSpeed(40);

        for (int pass = 0; pass < 2; pass++)
        {
            host.editing = pass == 0 ? I18n.t("autosetup.ui.menuEditorOpen") : null;
            host.running = pass == 1;

            String why = I18n.t(pass == 0 ? "autosetup.ui.menuEditorOpen" : "ui.main.errorNoEditsWhileRunning");

            refused(() -> setup.station("Ashby").setMaxTrainLength(30), IllegalStateException.class, why);
            refused(() -> setup.station("Ashby").setHome("BR 111"), IllegalStateException.class, why);
            refused(() -> setup.setDefaultLocSpeed(50), IllegalStateException.class, why);
            refused(() -> { try { setup.save(); } catch (java.io.IOException e) { throw new RuntimeException(e); } },
                IllegalStateException.class, why);

            assertEquals(setup.station("Ashby").getMaxTrainLength(), 12, "reading works, and nothing was written");
            assertEquals(setup.getDefaultLocSpeed(), 40);
        }

        assertEquals(host.saves, 0, "a refused save tells the host nothing");
    }

    /**
     * A bad value is refused with the editor's or the Layout setter's own message, and nothing is written.
     *
     * MUTATION: in `AutonomySetup.refuse`, drop the throw and the negative length passes unrefused.
     */
    @Test
    public void testABadValueIsRefusedWithTheEditorsMessage()
    {
        AutonomySetup.Station station = setup.station("Ashby");

        refused(() -> station.setMaxTrainLength(-1), IllegalArgumentException.class,
            I18n.t("autosetup.ui.errorMaxTrainLengthNegative"));
        refused(() -> station.setSpeedPercent(0), IllegalArgumentException.class,
            I18n.t("autolayout.ui.errorInvalidSpeedMultiplier"));
        refused(() -> station.setHome("Nobody"), IllegalArgumentException.class,
            I18n.f("route.ui.frameNoSuchLocomotive", "Nobody"));
        refused(() -> station.setAllowedTrains(AutonomySession.WhichTrains.WHITELIST, Arrays.asList("BR 111", "Nobody")),
            IllegalArgumentException.class, I18n.f("route.ui.frameNoSuchLocomotive", "Nobody"));
        refused(() -> setup.setDefaultLocSpeed(0), IllegalArgumentException.class,
            I18n.f("autolayout.errorDefaultLocSpeedRange"));
        refused(() -> setup.setMinDelay(setup.getMaxDelay() + 1), IllegalArgumentException.class,
            I18n.f("autolayout.errorMinDelayRange"));
        refused(() -> setup.setMaxDelay(-1), IllegalArgumentException.class, I18n.f("autolayout.errorMaxDelayRange"));
        refused(() -> setup.setPreArrivalSpeedReduction(0), IllegalArgumentException.class,
            I18n.f("autolayout.errorPreArrivalSpeedReductionRange"));
        refused(() -> setup.setPrioritizeAfterMinutes(-1), IllegalArgumentException.class,
            I18n.f("autolayout.errorMaxLocInactiveSecondsNegative"));

        assertEquals(station.getMaxTrainLength(), 0);
        assertEquals(station.getSpeedPercent(), 100);
        assertNull(station.getHome());
        assertEquals(setup.getDefaultLocSpeed(), Layout.DEFAULT_LOC_SPEED);
    }

    /**
     * Switching Atomic Routes off asks the host and is refused with its reason; switching it on never is.
     *
     * MUTATION: in `AutonomySetup.setAtomicRoutes`, skip the host's answer and the refusal is lost.
     */
    @Test
    public void testAtomicRoutesOffAsksTheHost()
    {
        host.atomicRefused = "measure the track first";

        refused(() -> setup.setAtomicRoutes(false), IllegalArgumentException.class, "measure the track first");
        assertTrue(setup.isAtomicRoutes());

        host.atomicRefused = null;
        setup.setAtomicRoutes(false);
        assertFalse(setup.isAtomicRoutes());
        setup.setAtomicRoutes(true);
        assertTrue(setup.isAtomicRoutes());
    }

    /**
     * Each global is stored in the active configuration as the railway reads it: minutes as seconds, a percentage as a
     * factor, a latency under 100 as off; and read back as the tab shows it.
     *
     * MUTATION: in `AutonomySetup.setPrioritizeAfterMinutes`, store the minutes and the stored seconds are wrong.
     */
    @Test
    public void testGlobalsAreStoredAsTheRailwayReadsThem()
    {
        setup.setMaxDelay(20);
        setup.setMinDelay(3);
        setup.setDefaultLocSpeed(40);
        setup.setPreArrivalSpeedReduction(30);
        setup.setMaxActiveTrains(2);
        setup.setMaxActiveTrains(-4);
        setup.setPrioritizeAfterMinutes(2);
        setup.setPathPreference(Layout.PathPreference.values()[1]);
        setup.setMaxLatency(50);
        setup.setTurnOnFunctionsOnDeparture(false);
        setup.setTurnOffFunctionsOnArrival(true);
        setup.setActivateRoutes(true);
        setup.setActivateRouteIDs(Arrays.asList(4, 7));

        assertEquals(setup.getMinDelay(), 3);
        assertEquals(setup.getMaxDelay(), 20);
        assertEquals(setup.getDefaultLocSpeed(), 40);
        assertEquals(setup.getPreArrivalSpeedReduction(), 30);
        assertEquals(session.fold().getGlobal("preArrivalSpeedReduction"), "0.3");
        assertEquals(setup.getMaxActiveTrains(), 2, "a negative number keeps the setting, as the Layout setter does");
        assertEquals(setup.getPrioritizeAfterMinutes(), 2);
        assertEquals(session.fold().getGlobal("maxLocInactiveSeconds"), "120");
        assertEquals(setup.getPathPreference(), Layout.PathPreference.values()[1]);
        assertEquals(setup.getMaxLatency(), 0, "under 100 milliseconds is off");
        assertFalse(setup.isTurnOnFunctionsOnDeparture());
        assertTrue(setup.isTurnOffFunctionsOnArrival());
        assertTrue(setup.isActivateRoutes());
        assertEquals(setup.getActivateRouteIDs(), Arrays.asList(4, 7));
        assertTrue(setup.isSimulate());
    }

    /**
     * The scratch Layout the globals are checked on retires no other: a railway stays the current one.
     *
     * MUTATION: in `Layout.forSettings`, pass true and the railway is retired.
     */
    @Test
    public void testCheckingASettingRetiresNoRailway()
    {
        Layout railway = new Layout(null);

        setup.setDefaultLocSpeed(45);

        assertTrue(railway.isCurrentLayout(), "checking a setting retired the railway");
        assertFalse(Layout.forSettings().isCurrentLayout());
    }

    /**
     * A global is read, and written, only after the host folds in what the running railway changed, so a slider the
     * user moved is neither read stale nor lost on save.
     *
     * MUTATION: in `AutonomySetup.putGlobal`, skip `host.foldTheRailway()` and the write folds nothing.
     */
    @Test
    public void testAGlobalFoldsTheRailwayFirst()
    {
        int was = host.folds;

        setup.getDefaultLocSpeed();
        assertEquals(host.folds, was + 1, "a read did not fold the railway first");

        setup.setDefaultLocSpeed(45);
        assertEquals(host.folds, was + 2, "a write did not fold the railway first");
    }

    /**
     * May arrive from is set only on a station: a square that is not one is refused with the editor's sentence for
     * it, not the last-way-in one.
     *
     * MUTATION: in `AutonomySetup.Station.setArrivalAllowed`, drop the not-a-station refusal and the square gets
     * another sentence.
     */
    @Test
    public void testMayArriveFromIsOnlyAStationsRow()
    {
        refused(() -> setup.station("Ashby").setArrivalAllowed(Side.E, false), IllegalArgumentException.class,
            I18n.t("autolayout.rules.notAStation"));
        assertTrue(session.getStore().getBarredArrivals(ashby).isEmpty(), "a bar was stored on a square, not a station");
    }

    /**
     * Closed while occupied round-trips: a blocker with no name is left out of the list, so the list handed back
     * is taken.
     *
     * MUTATION: in `AutonomySetup.Station.getUnavailableWhileOccupied`, add the null name and the list is refused.
     */
    @Test
    public void testUnavailableWhileOccupiedRoundTrips()
    {
        TileKey belton = new TileKey("P", 2, 1);
        session.getStore().setPointName(belton, "Belton");
        session.getStore().setBlockingPoints(ashby, Arrays.asList(new TileKey("P", 3, 1), belton));

        AutonomySetup.Station station = setup.station("Ashby");
        station.setUnavailableWhileOccupied(station.getUnavailableWhileOccupied());

        assertEquals(station.getUnavailableWhileOccupied(), Collections.singletonList("Belton"));
    }

    /**
     * A guard is refused with the guard window's sentence on a square that is no station, on no address, twice, and as
     * the station's other guard; nothing refused is kept.
     *
     * MUTATION: in `AutonomySetup.Station.addGuard`, drop the address check and address 0 is kept as "?".
     */
    @Test
    public void testAGuardIsRefusedWithTheEditorsSentence()
    {
        AutonomySetup.Station a = setup.station("Ashby");

        refused(() -> a.addExitGuard(88), IllegalArgumentException.class, I18n.t("autolayout.rules.notAStation"));
        session.getStore().setStation(ashby, true);
        refused(() -> a.addExitGuard(0), IllegalArgumentException.class,
            I18n.f("autosetup.ui.errorSignalAddressNotANumber", 0));
        a.addExitGuard(88);
        refused(() -> a.addExitGuard(88), IllegalArgumentException.class, I18n.f("autosetup.ui.signalAlreadyPaired", "88"));
        refused(() -> a.addEntryGuard(88), IllegalArgumentException.class,
            I18n.f("autosetup.ui.signalIsTheExitGuard", "88", session.stations().describeTile(ashby)));

        assertEquals(a.getExitGuards(), Collections.singletonList("88"));
        assertTrue(a.getEntryGuards().isEmpty(), "a refused entry guard was kept");
    }

    /**
     * A read fetches the session once and is made through the host, where writes are made: a window that changes its
     * session during the read cannot give it one session's squares and another's names (FR-327).
     *
     * MUTATION: in `AutonomySetup.getStationNames`, fetch the session again for each square and the read fails; in
     * `AutonomySetup.read`, fetch the session before `host.write` and the read fails.
     */
    @Test
    public void testAReadSeesOneSessionWhereTheWritesAreMade() throws Exception
    {
        AutonomySession first = session;
        switchLayoutTo(null, ashby);
        int[] fetches = {0};
        boolean[] fetchedOutside = {false};
        AutonomySetup switching = AutonomySetup.over(() ->
        {
            fetchedOutside[0] |= !host.insideWrite;
            return fetches[0]++ == 0 ? first : session;
        }, host);

        assertEquals(switching.getStationNames(), Collections.singletonList("Ashby"), "the read mixed two sessions");
        assertEquals(fetches[0], 1, "the read fetched the session more than once");
        assertEquals(host.writes, 1, "the read was not made through the host");
        assertFalse(fetchedOutside[0], "the read fetched its session outside the host's write");

        AutonomySetup.Station ashbyNow = AutonomySetup.over(() -> first, host).station("Ashby");
        ashbyNow.getPriority();
        ashbyNow.getHome();
        AutonomySetup.over(() -> first, host).getMinDelay();
        assertEquals(host.writes, 5, "a station's read or a setting's read was not made through the host");
    }

    private void switchLayoutTo(String name, TileKey square) throws Exception
    {
        File folder = Files.createTempDirectory("fr327b").toFile();
        folder.deleteOnExit();
        session = new AutonomySession(folder);
        session.open(Collections.emptyList());
        session.initialize("Main");
        if (name != null) session.getStore().setPointName(square, name);
    }

    /**
     * A Station kept across a layout switch never writes to the square it first named: it follows its name to the new
     * layout's square, and is refused where the name is gone or two squares have it.
     *
     * MUTATION: in `AutonomySetup.Station.tile`, keep the first square found and the write lands on the other station.
     */
    @Test
    public void testAKeptStationFollowsItsNameAfterALayoutSwitch() throws Exception
    {
        AutonomySetup.Station kept = setup.station("Ashby");
        TileKey moved = new TileKey("Q", 2, 3);

        switchLayoutTo("Brook", ashby);
        session.getStore().setPointName(moved, "Ashby");
        kept.setPriority(4);
        assertEquals(kept.getPriority(), 4);
        assertEquals(AutonomySetup.over(() -> session, host).station("Brook").getPriority(), 0);

        switchLayoutTo("Brook", ashby);
        refused(() -> kept.setPriority(5), IllegalStateException.class, I18n.f("autosetup.api.errorNoSuchStation", "Ashby"));
        assertEquals(AutonomySetup.over(() -> session, host).station("Brook").getPriority(), 0);
        refused(kept::getHome, IllegalStateException.class, I18n.f("autosetup.api.errorNoSuchStation", "Ashby"));

        switchLayoutTo(null, ashby);
        refused(() -> kept.setPriority(5), IllegalStateException.class, I18n.f("autosetup.api.errorNoSuchStation", "Ashby"));

        switchLayoutTo("Ashby", ashby);
        session.getStore().setPointName(moved, "ashby");
        refused(() -> kept.setPriority(5), IllegalStateException.class,
            I18n.f("autosetup.api.errorTwoStationsOneName", "Ashby", "P 1,1", "Q 2,3"));
    }

    /**
     * A station is renamed as the editor's Name row renames it: quotation marks dropped, trimmed, another square's name
     * refused with the editor's sentence; the `Station` kept follows its new name.
     *
     * MUTATION: in `AutonomySetup.Station.setName`, drop the `whyNotNamed` refusal and Belton's name is taken.
     */
    @Test
    public void testARenameIsTheEditorsRename()
    {
        AutonomySetup.Station station = setup.station("Ashby");
        station.setName("  \"Ashby Junction\" ");

        assertEquals(session.getStore().getPointName(ashby), "Ashby Junction");
        assertEquals(station.getName(), "Ashby Junction", "the kept Station lost its square");
        assertEquals(setup.station("ashby junction").getName(), "Ashby Junction");

        session.getStore().setPointName(new TileKey("P", 2, 1), "Belton");

        refused(() -> station.setName("belton"), IllegalArgumentException.class,
            I18n.f("autosetup.ui.errorPointNameTaken", "belton"));
        assertEquals(session.getStore().getPointName(ashby), "Ashby Junction", "a refused name was written");
    }

    /**
     * The calls added for the editor's name, caption, page and bulk tools, and the configuration steps, wait for a
     * setup edit in progress (here the window's Station Settings) and for a run, as every write does (D373 A), each
     * with the window's sentence, and write nothing.
     *
     * MUTATION: in `AutonomySetup.allowEveryPath`, `clearEveryPlacement` or `exportConfiguration`, call `read` instead
     * of `answer` and it goes through during a run.
     */
    @Test
    public void testTheToolsWaitForTheEditorAndForARun() throws Exception
    {
        File exported = Files.createTempFile("fr327", ".json").toFile();
        exported.deleteOnExit();
        setup.exportConfiguration("Main", exported);
        session.trains().placeLocomotive(ashby, "BR 111");

        for (int pass = 0; pass < 2; pass++)
        {
            host.editing = pass == 0 ? I18n.t("autosetup.ui.errorStationSettingsOpen") : null;
            host.running = pass == 1;

            String why = I18n.t(pass == 0 ? "autosetup.ui.errorStationSettingsOpen" : "ui.main.errorNoEditsWhileRunning");
            AutonomySetup.Station station = setup.station("Ashby");

            refused(() -> station.setName("Belton"), IllegalStateException.class, why);
            refused(station::showCaption, IllegalStateException.class, why);
            refused(station::removeCaptions, IllegalStateException.class, why);
            refused(() -> setup.setPageEnabled("P", false), IllegalStateException.class, why);
            refused(setup::allowEveryPath, IllegalStateException.class, why);
            refused(setup::clearEveryTrackLength, IllegalStateException.class, why);
            refused(setup::clearEveryMaxTrainLength, IllegalStateException.class, why);
            refused(setup::clearEveryHome, IllegalStateException.class, why);
            refused(setup::homeEveryPlacedTrain, IllegalStateException.class, why);
            Step[] steps = {() -> setup.newConfiguration("Spare"), () -> setup.saveConfigurationAs("Spare"),
                () -> setup.renameConfiguration("Main", "Spare"), () -> setup.deleteConfiguration("Main"),
                () -> setup.setActiveConfiguration("Main"), () -> setup.importConfiguration("Spare", exported),
                () -> setup.exportConfiguration("Main", exported)};

            for (Step step : steps) refused(() -> configure(step), IllegalStateException.class, why);
            refused(setup::clearEveryPlacement, IllegalStateException.class, why);
            Runnable[] squares = {() -> setup.setLinkName("P 1,1", "Yard"), () -> setup.setLinkUsed("P 1,1", false),
                () -> setup.pairLinks("P 1,1", "P 2,2"), () -> setup.unpairLink("P 1,1"),
                () -> setup.setOneWayRun("P 1,1", "P 2,2"), () -> station.setDepartToward(Side.E, Side.W, null)};
            for (Runnable write : squares) refused(write, IllegalStateException.class, why);
            assertEquals(setup.getConfigurationNames(), Collections.singletonList("Main"));
            assertEquals(session.trains().placementsAutonomyWillWrite().size(), 1, "a refused clear took the train off");

            assertEquals(station.getName(), "Ashby", "reading works, and nothing was written");
        }
    }

    private interface Step
    {
        void run() throws Exception;
    }

    private static void configure(Step step)
    {
        try
        {
            step.run();
        }
        catch (RuntimeException e)
        {
            throw e;
        }
        catch (Exception e)
        {
            throw new IllegalStateException("not a refusal: " + e, e);
        }
    }

    /**
     * The Autonomy tab's configuration steps: New and Save As copy the one in use, which a running configuration stays
     * and none running makes the copy; a name in use, a blank name and an unknown configuration are refused with the
     * tab's sentences; the window is told of a rename, and of a delete that leaves it nothing to save into.
     *
     * MUTATION: in `AutonomySetup.renameConfiguration`, drop `host.configurationRenamed` and the window is not told.
     */
    @Test
    public void testTheConfigurationStepsAreTheTabs() throws Exception
    {
        host.runs = "Main";
        setup.newConfiguration(" Spare ");
        assertEquals(setup.getConfigurationNames(), Arrays.asList("Main", "Spare"));
        assertEquals(setup.getActiveConfiguration(), "Main", "a copy took the place of the running configuration");

        refused(() -> configure(() -> setup.saveConfigurationAs("Spare ")), IllegalArgumentException.class,
            I18n.f("autosetup.ui.errorNameInUse", "Spare"));
        refused(() -> configure(() -> setup.newConfiguration(" ")), IllegalArgumentException.class,
            I18n.t("autosetup.api.errorConfigurationNameEmpty"));
        refused(() -> configure(() -> setup.renameConfiguration("Nowhere", "Night")), IllegalArgumentException.class,
            I18n.f("autosetup.api.errorNoSuchConfiguration", "Nowhere"));

        setup.renameConfiguration("Spare", "Night");
        assertEquals(setup.getConfigurationNames(), Arrays.asList("Main", "Night"));
        assertEquals(host.told, Collections.singletonList("renamed Spare Night"));

        setup.deleteConfiguration("Night");
        assertEquals(host.told.size(), 1, "the window was told of a delete that left its railway something");

        host.runs = null;
        setup.saveConfigurationAs("Copy");
        assertEquals(setup.getActiveConfiguration(), "Copy", "with none running, the copy is not the one in use");
        setup.deleteConfiguration("Copy");
        setup.deleteConfiguration("Main");
        assertTrue(setup.getConfigurationNames().isEmpty());
        assertEquals(host.told.get(host.told.size() - 1), "deleted", "the last delete was not told");
    }

    /**
     * Export writes the bundle the tab's Export writes, which Import reads back as a configuration.
     *
     * MUTATION: in `AutonomySetup.exportConfiguration`, write `getConfiguration` instead of `exportBundle` and the
     * file is no bundle.
     */
    @Test
    public void testExportWritesWhatImportReads() throws Exception
    {
        File out = Files.createTempFile("fr327", ".json").toFile();
        out.deleteOnExit();
        setup.exportConfiguration("Main", out);

        org.json.JSONObject file = new org.json.JSONObject(new String(Files.readAllBytes(out.toPath()), "UTF-8"));

        assertEquals(SessionImport.detectImportFormat(file), SessionImport.ImportFormat.BUNDLE);
        refused(() -> configure(() -> setup.exportConfiguration("Nowhere", out)), IllegalArgumentException.class,
            I18n.f("autosetup.api.errorNoSuchConfiguration", "Nowhere"));
    }

    /**
     * Import takes what Export writes, as a new configuration that is the one in use where none runs; a name in use,
     * the running configuration, an old autonomy.json and a file of another kind are refused with the tab's sentences.
     *
     * MUTATION: in `AutonomySetup.importConfiguration`, drop the name-in-use refusal and the import replaces "Night".
     */
    @Test
    public void testAnImportIsTheTabs() throws Exception
    {
        File out = Files.createTempFile("fr327", ".json").toFile();
        out.deleteOnExit();
        setup.exportConfiguration("Main", out);

        assertTrue(setup.importConfiguration(" Night ", out) >= 0);
        assertEquals(setup.getConfigurationNames(), Arrays.asList("Main", "Night"));
        assertEquals(setup.getActiveConfiguration(), "Night", "with none running, the import is not the one in use");
        assertEquals(host.told, Collections.singletonList("loaded import Night"));
        refused(() -> configure(() -> setup.importConfiguration("Night", out)), IllegalArgumentException.class,
            I18n.f("autosetup.ui.errorNameInUse", "Night"));

        host.runs = "Main";
        refused(() -> configure(() -> setup.importConfiguration("Main", out)), IllegalArgumentException.class,
            I18n.f("autosetup.ui.errorImportIntoConfigurationInUse", "Main",
                I18n.t("autosetup.ui.menuAutonomy") + " > " + I18n.f("autosetup.ui.menuConfigurations", "Main")));

        Files.write(out.toPath(), "{\"points\": []}".getBytes("UTF-8"));
        refused(() -> configure(() -> setup.importConfiguration("Old", out)), IllegalArgumentException.class,
            I18n.f("autosetup.api.errorImportLegacy", "Autonomy > Manage Configurations > Import..."));
        Files.write(out.toPath(), "{}".getBytes("UTF-8"));
        refused(() -> configure(() -> setup.importConfiguration("Odd", out)), IllegalArgumentException.class,
            I18n.t("autosetup.ui.errorImportUnrecognised"));
        assertEquals(setup.getConfigurationNames(), Arrays.asList("Main", "Night"), "a refused import left something");

        // With no configuration, the menu has no Manage Configurations: Import sits under Autonomy itself
        host.runs = null;
        setup.deleteConfiguration("Main");
        setup.deleteConfiguration("Night");
        Files.write(out.toPath(), "{\"points\": []}".getBytes("UTF-8"));
        refused(() -> configure(() -> setup.importConfiguration("Old", out)), IllegalArgumentException.class,
            I18n.f("autosetup.api.errorImportLegacy", "Autonomy > Import..."));
    }

    /**
     * A configuration step whose write fails reaches the caller as an `IOException`, not as a quiet success.
     *
     * MUTATION: in `AutonomySetup.configure`, empty the `UncheckedIOException` catch and the failed copy passes.
     */
    @Test
    public void testAFailedWriteIsAnIOException() throws Exception
    {
        session.save();
        File where;
        try (java.util.stream.Stream<java.nio.file.Path> files = Files.walk(folder.toPath()))
        {
            where = files.filter(f -> f.getFileName().toString().equals("configuration-Main.json")).findFirst()
                .orElseThrow(() -> new AssertionError("precondition: Main is on disk")).getParent().toFile();
        }
        File blocked = new File(where, "configuration-Copy.json");
        assertTrue(blocked.mkdir() && new File(blocked, "in the way").createNewFile(), "precondition: a folder in the way");

        try
        {
            setup.saveConfigurationAs("Copy");
            fail("a failed write passed quietly");
        }
        catch (java.io.IOException expected)
        {
            assertNotNull(expected.getMessage());
        }
    }

    /**
     * Choosing the configuration in use: without a window the store's choice, saved; with one, the window's load, and a
     * load that leaves the one before in use is refused with the reason to look at the Auto tab.
     *
     * MUTATION: in `AutonomySetup.setActiveConfiguration`, drop the not-loaded refusal and the failed load passes.
     */
    @Test
    public void testChoosingAConfigurationIsTheTabsLoad() throws Exception
    {
        setup.saveConfigurationAs("Night");
        setup.setActiveConfiguration("Main");
        assertEquals(setup.getActiveConfiguration(), "Main");
        refused(() -> configure(() -> setup.setActiveConfiguration("Nowhere")), IllegalArgumentException.class,
            I18n.f("autosetup.api.errorNoSuchConfiguration", "Nowhere"));

        host.window = true;
        refused(() -> configure(() -> setup.setActiveConfiguration("Night")), IllegalArgumentException.class,
            I18n.f("autosetup.api.errorConfigurationNotLoaded", "Night"));
        assertEquals(host.told.get(host.told.size() - 1), "loaded Night", "the window was not asked to load it");
        assertEquals(setup.getActiveConfiguration(), "Main");

        host.editing = I18n.t("autosetup.ui.menuEditorOpen");
        refused(() -> configure(() -> setup.setActiveConfiguration("Main")), IllegalStateException.class,
            I18n.t("autosetup.ui.menuEditorOpen"));
    }

    /**
     * Clear Locomotives takes every train off the setup, and the save names them, so the window's rebuild leaves them
     * off the railway rather than putting them back where they stand.
     *
     * MUTATION: in `AutonomySetup.clearEveryPlacement`, skip `notePlacementsEdited` and the save names no train.
     */
    @Test
    public void testClearLocomotivesNamesTheTrainsToTheSave() throws Exception
    {
        session.trains().placeLocomotive(ashby, "BR 111");
        assertEquals(setup.clearEveryPlacement(), 1);
        assertEquals(setup.clearEveryPlacement(), 0, "a second clear found a train");

        setup.save();
        assertEquals(host.lifted, Collections.singleton("BR 111"), "the save did not name the train taken off");
        host.lifted.clear();
        setup.save();
        assertTrue(host.lifted.isEmpty(), "a later save named it again");
    }

    /**
     * A train Clear Locomotives took off, then placed again by another door before the save (the editor, a reload of
     * the setup), is not named to that save: the rebuild must not put it where the setup says over where it stands.
     *
     * MUTATION: in `SetupTrains.takePlacementsEdited`, keep the trains placed again and the save names BR 111.
     */
    @Test
    public void testATrainPlacedAgainSinceAClearIsNotNamedToTheSave() throws Exception
    {
        session.trains().placeLocomotive(ashby, "BR 111");
        setup.clearEveryPlacement();
        session.trains().placeLocomotive(ashby, "BR 111");

        setup.save();
        assertTrue(host.lifted.isEmpty(), "the save named a train placed again since the clear");
    }

    /**
     * A setup opened while its pages are not there keeps its trains through a save, in every configuration.
     *
     * MUTATION: in `AutonomySession.save`, reconcile where pages are missing too, and this fails.
     */
    @Test
    public void testASaveWithoutItsPagesKeepsEveryTrain() throws Exception
    {
        session.trains().placeLocomotive(ashby, "BR 111");
        session.save();
        setup.saveConfigurationAs("Copy");

        AutonomySession without = new AutonomySession(folder);
        without.open(Collections.emptyList());
        without.save();

        AutonomySession again = new AutonomySession(folder);
        again.open(Collections.emptyList());
        for (String name : new String[] {"Main", "Copy"}) assertTrue(again.getStore().getConfiguration(name).getJSONObject("points")
            .getJSONObject(ashby.toString()).toString().contains("BR 111"), name + " lost its train: " + again.getStore().getConfiguration(name));
    }

    /**
     * A configuration step first saves what the program changed and has not saved, as `save` does, so the window
     * builds it before the step folds the railway: a Clear Locomotives reaches the save, trains named, before Export.
     * A saved setup is not saved again.
     *
     * MUTATION: in `AutonomySetup.saveFirst`, skip the save and Export saves nothing first.
     */
    @Test
    public void testAConfigurationStepSavesTheUnsavedChangesFirst() throws Exception
    {
        File file = new File(folder, "main.json");

        session.trains().placeLocomotive(ashby, "BR 111");
        session.save();
        setup.saveConfigurationAs("Copy");
        assertEquals(host.saves, 0, "a saved setup was saved again");

        assertEquals(setup.clearEveryPlacement(), 1);
        setup.exportConfiguration("Main", file);
        assertEquals(host.saves, 1, "Export did not save the clear first");
        assertEquals(host.lifted, Collections.singleton("BR 111"), "the save before Export did not name the train");
    }

    /**
     * A program's write is held for its save, which the window's folds then make first; its save, and a configuration
     * step, which saves at once, let it go, and a read holds nothing.
     *
     * MUTATION: in `AutonomySetup.answer`, drop `s.programWrote |= s.isDirty()` and a write is not held (or in `save`,
     * drop `s.programWrote = false` and the save does not let it go).
     */
    @Test
    public void testAProgramsWritesAreHeldUntilItsSave() throws Exception
    {
        setup.getDefaultLocSpeed();
        assertFalse(session.holdsAProgramsWrites(), "a read is held as a write");
        setup.setDefaultLocSpeed(44);
        assertTrue(session.holdsAProgramsWrites(), "a write is not held for the save");
        setup.save();
        assertFalse(session.holdsAProgramsWrites(), "the save did not let the write go");

        setup.setDefaultLocSpeed(45);
        setup.saveConfigurationAs("Copy");
        assertFalse(session.holdsAProgramsWrites(), "Save As, saved at once, still holds the write");
    }

    /**
     * A write a door saved (Is Active saves the setup, building nothing) is held until the program's save builds it: a
     * later call that changes nothing does not let it go, or the window's next fold would write the older railway over it.
     *
     * MUTATION: in `AutonomySetup.answer`, set `s.programWrote = s.isDirty()` and the call that changes nothing lets it go.
     */
    @Test
    public void testAWriteADoorSavedIsHeldUntilItIsBuilt() throws Exception
    {
        session.trains().placeLocomotive(ashby, "BR 111");
        session.save();
        setup.setDefaultLocSpeed(44);
        setup.setLocomotiveActive("BR 111", false);
        assertEquals(host.saves, 0, "Is Active built the railway");
        assertTrue(session.holdsAProgramsWrites(), "Is Active's save let the write go");

        assertEquals(setup.clearEveryHome(), 0);
        assertEquals(host.saves, 0, "something built the railway");
        assertTrue(session.holdsAProgramsWrites(),
            "the write was saved by a door and never built, and a fold no longer saves and builds it first");
    }

    /**
     * A configuration step saves and builds a write a door saved first, as it does an unsaved one, since the step's
     * load folds the railway: Rename here.
     *
     * MUTATION: in `AutonomySetup.saveFirst`, ask `isDirty` alone and Rename builds nothing first.
     */
    @Test
    public void testAConfigurationStepBuildsAWriteADoorSavedFirst() throws Exception
    {
        session.trains().placeLocomotive(ashby, "BR 111");
        session.save();
        setup.setDefaultLocSpeed(44);
        setup.setLocomotiveActive("BR 111", false);
        setup.renameConfiguration("Main", "Day");
        assertEquals(host.saves, 1, "Rename did not save and build the write a door saved first");
        assertFalse(session.holdsAProgramsWrites(), "the write is still held once built");
    }

    /**
     * A page is named as the track diagram names it; one it does not have is refused with the diagram's own sentence.
     *
     * MUTATION: in `AutonomySetup.page`, return the name unchecked and the unknown page reads as enabled.
     */
    @Test
    public void testAnUnknownPageIsRefused()
    {
        assertEquals(setup.getPageNames(), Collections.singletonList("P"));
        refused(() -> setup.isPageEnabled("Nowhere"), IllegalArgumentException.class,
            I18n.f("layout.ui.errorLayoutPageDoesNotExist", "Nowhere"));
    }

    /**
     * Showing a caption is a station's row: a named square that is no station is refused with the editor's sentence.
     *
     * MUTATION: in `AutonomySetup.Station.showCaption`, drop the not-a-station refusal and nothing is said.
     */
    @Test
    public void testOnlyAStationShowsACaption()
    {
        refused(() -> setup.station("Ashby").showCaption(), IllegalArgumentException.class,
            I18n.t("autolayout.rules.notAStation"));
        assertFalse(setup.station("Ashby").hasCaption());
    }

    /**
     * Pausing a train goes through while a run holds the setup, as its Is Active tick does (D423), and is saved at once;
     * an open editor still refuses it, and so does an unknown train.
     *
     * MUTATION: in `AutonomySetup.setLocomotiveActive`, ask `editable()` instead of `unheld()` and the run refuses it.
     */
    @Test
    public void testPausingATrainGoesThroughARunButNotAnOpenEditor() throws Exception
    {
        host.running = true;
        setup.setLocomotiveActive("BR 111", false);
        assertEquals(setup.getPausedLocomotives(), Collections.singleton("BR 111"), "the run refused the pause");
        AutonomySession read = new AutonomySession(folder);
        read.open(Collections.emptyList());
        assertEquals(read.fold().getPausedLocomotives(), Collections.singleton("BR 111"), "not saved");

        host.editing = I18n.t("autosetup.ui.menuEditorOpen");
        refused(() -> configure(() -> setup.setLocomotiveActive("BR 111", true)), IllegalStateException.class,
            I18n.t("autosetup.ui.menuEditorOpen"));
        host.editing = null;
        refused(() -> configure(() -> setup.setLocomotiveActive("Nobody", false)), IllegalArgumentException.class,
            I18n.f("route.ui.frameNoSuchLocomotive", "Nobody"));

        setup.setLocomotiveActive("BR 111", true);
        assertTrue(setup.getPausedLocomotives().isEmpty(), "set going again");
    }
}
