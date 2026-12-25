package core;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.DiagramMonitor;
import org.traincontrol.automationui.GraphReducer.ReducedEdge;
import org.traincontrol.automationui.RailwayFold;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import support.Components;
import support.LayoutSandbox;
import support.LogTap;
import support.TestStation;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import static support.AutoGraphs.twoWay;

/**
 * A paused train stays paused, and is kept out of Autonomy and Return Home (FR-117).
 *
 * On a ring of four stations of this class's own, with two locomotives of its own: the railway's file says which trains
 * are paused and a file read back says it again; Return Home leaves a paused train where it stands and moves it out of
 * nobody's way; the diagram's mark for a paused train says so.  And on Adam's frozen railway (`test/operator_layout`), the
 * setup records the pause, builds it, saves it, and takes in one made on the railway.
 */
public class testAPausedTrainStaysPaused
{
    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;

    /** Clear of the other suites' feedback ranges. */
    private static final int S88_BASE = 8760;

    private static final String ALPHA = "FR-117 alpha";
    private static final String BRAVO = "FR-117 bravo";
    private static final String SETUP_TRAIN = "FR-117 in the setup";

    /** The key the railway's file lists its paused trains under - the file's contract, so spelled out here. */
    private static final String PAUSED = "pausedLocomotives";

    /** What the model logged, as the log window shows it. */
    private static final List<String> logged = Collections.synchronizedList(new ArrayList<String>());

    private static final Handler listening = LogTap.messagesInto(logged);

    /** His setup as it was found, which each claim about the setup starts from. */
    private static JSONObject hisSetup;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        File frozen = new File("test/operator_layout");

        if (!frozen.isDirectory()) throw new AssertionError("test/operator_layout is not here");

        // HIS FROZEN RAILWAY, for the setup's claim; the ring's claims load their own configuration over it
        sandbox = LayoutSandbox.open(frozen);

        model = TestStation.simulatedInDebug();
        model.stop();

        model.newMM2Locomotive(ALPHA, 2404);
        model.newMM2Locomotive(BRAVO, 2405);
        model.newMM2Locomotive(SETUP_TRAIN, 2406);

        Logger.getLogger(MarklinControlStation.class.getName()).addHandler(listening);

        hisSetup = openSetup().edits().snapshotSetup();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(listening);

        try
        {
            if (model != null)
            {
                for (String name : new String[] {ALPHA, BRAVO, SETUP_TRAIN}) model.deleteLoc(name);

                model.stop();
            }
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    /** Every train set going again, so no claim inherits another's pause. */
    @AfterMethod(alwaysRun = true)
    public void unpause()
    {
        for (String name : new String[] {ALPHA, BRAVO, SETUP_TRAIN})
        {
            MarklinLocomotive train = model.getLocByName(name);

            if (train != null) train.setAutonomyPaused(false);
        }
    }

    /**
     * The pause is read and set without the locomotive's monitor, which a command holds for as long as its network
     * write is stuck: the Train tab reads it every second on the event thread, and must not freeze behind that write.
     *
     * MUTATION: put `synchronized (this)` back around the read in `Locomotive.isAutonomyPaused`, and this fails.
     */
    @Test(timeOut = 60000)
    public void testThePauseIsReadWithoutTheLocomotivesMonitor() throws Exception
    {
        final MarklinLocomotive train = model.getLocByName(ALPHA);
        final ExecutorService asking = Executors.newSingleThreadExecutor();

        // As a command stuck in its write holds it
        Components.withTheMonitorHeld(train, () ->
        {
            try
            {
                asking.submit(() -> train.setAutonomyPaused(true)).get(2, TimeUnit.SECONDS);

                assertTrue(asking.submit(train::isAutonomyPaused).get(2, TimeUnit.SECONDS),
                    "the pause just set did not read back");

                return null;
            }
            catch (TimeoutException e)
            {
                throw new AssertionError("the pause waited for the locomotive's monitor, which a stuck command holds", e);
            }
            finally
            {
                asking.shutdownNow();
            }
        });
    }

    /**
     * The railway's file lists the paused trains, and a file read back pauses those and sets every other train going.
     *
     * MUTATION: leave the list out of the file, or leave a train the file does not list as it was, and this fails.
     */
    @Test
    public void testThePauseIsWrittenWithTheRailwayAndReadBack() throws Exception
    {
        Layout layout = load(ring(ALPHA, BRAVO));

        MarklinLocomotive alpha = model.getLocByName(ALPHA);
        MarklinLocomotive bravo = model.getLocByName(BRAVO);

        alpha.setAutonomyPaused(true);

        JSONObject written = new JSONObject(layout.toJSON());

        assertEquals(names(written.optJSONArray(PAUSED)), Collections.singletonList(ALPHA), "with " + ALPHA + " paused,"
            + " the railway's file lists as paused " + written.opt(PAUSED) + ", so the configuration forgets the pause");

        alpha.setAutonomyPaused(false);
        bravo.setAutonomyPaused(true);

        load(written.toString());

        assertTrue(alpha.isAutonomyPaused(), "a file listing " + ALPHA + " as paused loaded it running");

        assertFalse(bravo.isAutonomyPaused(), "a file that does not list " + BRAVO + " left it paused from before the load");

        // A FILE THAT LISTS NOBODY sets everybody going, and a railway with nobody paused writes no list
        load(ring(ALPHA, BRAVO));

        assertFalse(alpha.isAutonomyPaused(), "a file listing nobody as paused left " + ALPHA + " paused");

        assertFalse(new JSONObject(model.getAutoLayout().toJSON()).has(PAUSED), "a railway with nobody paused still"
            + " writes the list, so every configuration file grows a key that means nothing to it");
    }

    /**
     * A configuration that lists paused trains names them in the log as it loads, an import's load among them, and one
     * that lists nobody says nothing about pauses.
     *
     * MUTATION: drop the line, or write it for a configuration that pauses nobody, and this fails.
     */
    @Test
    public void testTheLogNamesThePausedTrainsAsAConfigurationLoads()
    {
        JSONObject both = new JSONObject(ring(ALPHA, BRAVO));

        both.put(PAUSED, new JSONArray(Arrays.asList(BRAVO, ALPHA)));

        logged.clear();

        load(both.toString());

        String expected = I18n.f("autolayout.infoPausedLocomotives", ALPHA + ", " + BRAVO);

        assertTrue(anyLogged(expected), "a configuration pausing " + ALPHA + " and " + BRAVO + " loaded without the log"
            + " saying \"" + expected + "\": " + logged);

        logged.clear();

        load(ring(ALPHA, BRAVO));

        assertEquals(loggedStarting(I18n.f("autolayout.infoPausedLocomotives", "#")), Collections.emptyList(),
            "a configuration pausing nobody logged a line about pauses");
    }

    /**
     * Return Home leaves a paused train where it stands: no move for it, the others brought home, and its check after the
     * run says everyone is home - the one the window reports a stopped run by.
     *
     * MUTATION: plan a paused train home like any other, and this fails.
     */
    @Test
    public void testReturnHomeLeavesAPausedTrainWhereItStands()
    {
        Layout layout = load(ring(ALPHA, BRAVO));

        assertTrue(layout.moveLocomotive(ALPHA, "PT C", false), "precondition: " + ALPHA + " could not be moved to PT C");
        assertTrue(layout.moveLocomotive(BRAVO, "PT D", false), "precondition: " + BRAVO + " could not be moved to PT D");

        MarklinLocomotive alpha = model.getLocByName(ALPHA);

        alpha.setAutonomyPaused(true);

        logged.clear();

        HomeStaging.Plan plan = layout.planReturnToHome();

        assertTrue(plan.isPossible(), "with " + BRAVO + " away from home, Return Home found nothing to do: "
            + plan.getOutcome());

        assertTrue(anyLogged(I18n.f("autolayout.infoReturnToHomePaused", ALPHA)), "Return Home left the paused " + ALPHA
            + " where it stands and the log does not say so: " + logged);

        assertNull(moveOf(plan, alpha), "Return Home plans the paused " + ALPHA);

        for (HomeStaging.Move move : plan.getMoves())
        {
            assertTrue(layout.moveLocomotive(move.getLocomotive().getName(), move.getEnd().getName(), false),
                "the move " + move + " was refused");
        }

        assertEquals(layout.getLocomotiveLocation(alpha).getName(), "PT C", "the paused train did not stay where it stood");

        // PAUSED_AWAY, and not ALREADY_HOME, since the paused one stands away (OB-355); the window counts it as done
        assertEquals(layout.triageReturnToHome(), HomeStaging.Outcome.PAUSED_AWAY, "with every train but the paused"
            + " one home, Return Home's check after a run does not say only the paused one is away, and the window"
            + " reports the run stopped");
    }

    /**
     * A paused train standing on another's home is not moved out of its way - one with no home of its own, which the
     * search would otherwise move as it moves any train with nowhere to be.
     *
     * Control: set going, the same train is moved out of the way, or this claim could not tell.
     *
     * MUTATION: let the search move a paused train as it moves a train with nowhere to be, and this fails.
     */
    @Test
    public void testReturnHomeDoesNotMoveAPausedTrainOutOfTheWay()
    {
        Layout layout = load(ring(null, BRAVO));

        MarklinLocomotive alpha = model.getLocByName(ALPHA);

        assertTrue(layout.moveLocomotive(BRAVO, "PT D", false), "precondition: " + BRAVO + " could not be moved to PT D");

        // ON BRAVO'S HOME, which is claimed, so ALPHA has no home of its own
        assertTrue(layout.moveLocomotive(ALPHA, "PT B", false), "precondition: " + ALPHA + " could not be put on PT B");

        assertNull(layout.getHomeStation(alpha), "precondition: " + ALPHA + " was given a home, so it is not the train"
            + " with nowhere to be that the search moves out of the way");

        alpha.setAutonomyPaused(true);

        HomeStaging.Plan plan = layout.planReturnToHome();

        assertNull(moveOf(plan, alpha), "Return Home moves the paused " + ALPHA + " off " + BRAVO + "'s home ("
            + plan.getOutcome() + ")");

        // CONTROL
        alpha.setAutonomyPaused(false);

        assertNotNull(moveOf(layout.planReturnToHome(), alpha), "precondition: set going, " + ALPHA + " is not moved out of " + BRAVO + "'s way either, so"
            + " this claim cannot tell a paused train from any other");
    }

    /** The plan's first move of this train, or null. */
    private static HomeStaging.Move moveOf(HomeStaging.Plan plan, MarklinLocomotive train)
    {
        return plan.getMoves().stream().filter(move -> move.getLocomotive().equals(train)).findFirst().orElse(null);
    }

    /**
     * The diagram's mark for a train standing still says whether it is paused, and pausing one is a new picture.
     *
     * MUTATION: mark every standing train the same, or leave the pause out of what makes a picture new, and this fails.
     */
    @Test
    public void testTheDiagramMarksAPausedTrain()
    {
        final Layout layout = load(ring(ALPHA, BRAVO));

        Map<String, TileKey> tiles = new LinkedHashMap<>();

        tiles.put("PT A", new TileKey("FR-117", 0, 0));
        tiles.put("PT B", new TileKey("FR-117", 1, 0));
        tiles.put("PT C", new TileKey("FR-117", 2, 0));
        tiles.put("PT D", new TileKey("FR-117", 3, 0));

        AtomicInteger pictures = new AtomicInteger();

        DiagramMonitor monitor = new DiagramMonitor(() -> layout, new LinkedHashMap<String, ReducedEdge>(), tiles,
            overlays -> pictures.incrementAndGet());

        monitor.refresh();

        Supplier<TileOverlay> onA = () -> monitor.getPublished().get(tiles.get("PT A"));

        TileOverlay atA = onA.get();

        assertTrue(atA != null && atA.isParked(), "precondition: " + ALPHA + " is not drawn standing on PT A: " + atA);

        assertFalse(atA.isPaused(), ALPHA + " is drawn paused before anybody paused it");

        model.getLocByName(ALPHA).setAutonomyPaused(true);

        int before = pictures.get();

        monitor.refresh();

        assertEquals(pictures.get(), before + 1, "pausing " + ALPHA + " drew nothing new: the picture was taken to be"
            + " the same one");

        assertTrue(onA.get().isPaused(), "the paused " + ALPHA + " is not drawn paused: " + onA.get());

        assertFalse(monitor.getPublished().get(tiles.get("PT B")).isPaused(), BRAVO + ", not paused, is drawn paused");
    }

    /**
     * The setup records a pause: the door pauses the train and lists it, the configuration built from the setup carries
     * it to the railway, it is saved, and setting the train going takes it out again.  And a pause made on the railway -
     * the Auto tab's button - is taken into the setup by the fold, and taken out by it too.
     *
     * MUTATION: leave the setup's list out of what is built, or out of what the fold takes, and this fails.
     */
    @Test
    public void testTheSetupKeepsThePauseAndTheRailwayReadsIt() throws Exception
    {
        MarklinLocomotive train = model.getLocByName(SETUP_TRAIN);
        HisSetup setup = new HisSetup();
        AutonomySession session = setup.session;

        session.fold().setActive(train, false);

        assertTrue(train.isAutonomyPaused(), "the setup's door did not pause the train");

        assertEquals(setup.paused(), Collections.singletonList(SETUP_TRAIN), "the"
            + " setup does not list the train it paused");

        // BUILT: the railway reads it, with the train told otherwise first
        String built = session.buildConfiguration();

        assertEquals(names(new JSONObject(built).optJSONArray(PAUSED)), Collections.singletonList(SETUP_TRAIN), "the"
            + " configuration built from the setup does not list the paused train");

        train.setAutonomyPaused(false);

        model.parseAuto(built);

        assertTrue(train.isAutonomyPaused(), "the railway built from the setup has the paused train running");

        assertEquals(new ArrayList<>(openSetup().fold().getPausedLocomotives()), Collections.singletonList(SETUP_TRAIN),
            "the pause was not saved: the setup read back from its folder does not list it");

        session.fold().setActive(train, true);

        assertFalse(train.isAutonomyPaused(), "the setup's door did not set the train going again");

        assertTrue(setup.paused().isEmpty(), "the setup still lists " + setup.paused());

        assertFalse(new JSONObject(session.buildConfiguration()).has(PAUSED), "a setup with nobody paused still builds"
            + " the list");

        // THE FOLD: paused on the railway, as the Auto tab's button does, and taken into the setup
        setup.build();

        train.setAutonomyPaused(true);

        setup.foldTheSettings();

        assertTrue(setup.pauses(SETUP_TRAIN), "a train paused on the railway is not in the"
            + " setup after the fold: " + setup.paused());

        // AND SET GOING ON THE RAILWAY, taken out by the fold
        setup.recordHowItIsBuilt();

        train.setAutonomyPaused(false);

        setup.foldTheSettings();

        assertFalse(setup.pauses(SETUP_TRAIN), "a train set going on the railway is still"
            + " paused in the setup after the fold");
    }

    /**
     * A fold brings the record of how the railway was built up to date with what it takes (OB-343): left behind, a
     * pause the fold took and then undone on the railway read as unchanged, and the setup's older answer stood.
     *
     * MUTATION: leave the record as it was after a fold, and this fails.
     */
    @Test
    public void testAFoldBringsTheRecordOfHowTheRailwayWasBuiltUpToDate() throws Exception
    {
        MarklinLocomotive train = model.getLocByName(SETUP_TRAIN);
        HisSetup setup = new HisSetup();
        JSONObject asBuilt = setup.asBuilt;

        assertFalse(asBuilt.has(PAUSED), "precondition: the railway was built with somebody paused");

        // THE SETTINGS FOLD: a pause made on the railway is taken into the setup, and into the record
        train.setAutonomyPaused(true);

        setup.foldTheSettings();

        assertTrue(setup.pauses(SETUP_TRAIN), "precondition: the fold did not take the pause into"
            + " the setup");

        assertEquals(names(asBuilt.optJSONArray(PAUSED)), Collections.singletonList(SETUP_TRAIN), "the fold took the pause"
            + " into the setup and left the record of how the railway was built without it");

        // SET GOING: the railway's list is empty again, as when it was built, and the fold must take that into the setup
        train.setAutonomyPaused(false);

        setup.foldTheSettings();

        assertFalse(setup.pauses(SETUP_TRAIN), "a train paused and then set going on the railway"
            + " is paused in the setup after the second fold");

        assertFalse(asBuilt.has(PAUSED), "the record still lists a pause the railway has stopped writing");

        // THE WHOLE FOLD: the record is the railway's settings as they stand
        train.setAutonomyPaused(true);

        setup.foldEverything();

        assertTrue(setup.pauses(SETUP_TRAIN), "precondition: the whole fold did not take the"
            + " pause into the setup");

        assertTrue(asBuilt.similar(RailwayFold.globalsOf(new JSONObject(setup.running.toJSON()))), "the whole fold wrote the"
            + " railway's settings into the setup and left the record of how it was built as it was: " + asBuilt);

        // AND THE RECORD SHARES NOTHING WITH THE SETUP'S SETTINGS: changing one leaves the other
        asBuilt.getJSONArray(PAUSED).put("Not A Train");

        assertFalse(setup.pauses("Not A Train"), "the record and the setup's list are one array");

        train.setAutonomyPaused(false);

        setup.foldEverything();

        assertFalse(setup.pauses(SETUP_TRAIN), "precondition: the whole fold did not take the"
            + " train's going into the setup");
    }

    /**
     * An edit session's Cancel puts the setup back and keeps what the railway changed alone while it was open
     * (OB-343): the settings a fold took are the railway's, not the edit's, to undo.
     *
     * MUTATION: leave what the fold took out of the restore, or keep the edit, and this fails.
     */
    @Test
    public void testAnEditSessionsRestoreKeepsWhatTheRailwayChangedAlone() throws Exception
    {
        HisSetup setup = new HisSetup();
        AutonomySession session = setup.session;

        JSONObject opened = session.edits().snapshotSetup();

        try
        {
            session.edits().beginEditSession();

            // THE RAILWAY ALONE: paused, and folded into the setup
            model.getLocByName(SETUP_TRAIN).setAutonomyPaused(true);

            setup.foldTheSettings();

            assertTrue(setup.pauses(SETUP_TRAIN), "precondition: the fold did not take the pause");

            // AN EDIT OF THE SETUP'S OWN
            session.fold().setLocomotivesPaused(Collections.singletonList(ALPHA), true);

            assertTrue(setup.pauses(ALPHA), "precondition: the edit was not made");

            session.edits().restoreSetup(opened);

            assertTrue(setup.pauses(SETUP_TRAIN), "Cancel took back a pause the railway made alone"
                + " while the edit session was open");

            assertFalse(setup.pauses(ALPHA), "Cancel kept an edit of the setup's own: " + setup.paused());
        }
        finally
        {
            session.edits().endEditSession();
        }

        // OUTSIDE AN EDIT SESSION a restore is the snapshot, whatever was folded before it
        session.fold().setLocomotivesPaused(Collections.singletonList(SETUP_TRAIN), true);

        session.edits().restoreSetup(opened);

        assertFalse(setup.pauses(SETUP_TRAIN), "a restore outside an edit session kept what the"
            + " snapshot did not have: " + setup.paused());
    }

    /** A session over the folder of the sandbox, read back from it. */
    private static AutonomySession openSetup() throws Exception
    {
        AutonomySession session = new AutonomySession(sandbox.getFolder());

        session.open(LayoutSandbox.wiredPages(model));

        return session;
    }

    /** His setup as it was found, with nobody paused, its railway built, and the record of how that was built. */
    private static final class HisSetup
    {
        final AutonomySession session;
        final String configuration;
        Layout running;
        JSONObject asBuilt;

        HisSetup() throws Exception
        {
            session = openSetup();

            session.edits().restoreSetup(new JSONObject(hisSetup.toString()));

            configuration = session.getStore().getActiveConfiguration();

            assertNotNull(configuration, "precondition: his railway has no active configuration");

            for (Locomotive each : model.getLocomotives()) each.setAutonomyPaused(false);

            session.fold().setLocomotivesPaused(paused(), false);

            build();
        }

        void build() throws Exception
        {
            model.parseAuto(session.buildConfiguration());

            running = model.getAutoLayout();

            recordHowItIsBuilt();
        }

        void recordHowItIsBuilt() throws Exception
        {
            asBuilt = RailwayFold.globalsOf(new JSONObject(running.toJSON()));
        }

        /** Takes the railway's settings into the setup, and into the record. */
        void foldTheSettings() throws Exception
        {
            session.fold().captureTheRailwaysSettings(running.toJSON(), configuration, asBuilt);
        }

        /** The same with where the trains stand. */
        void foldEverything() throws Exception
        {
            session.fold().captureFromLayout(running.toJSON(), configuration, asBuilt);
        }

        List<String> paused()
        {
            return new ArrayList<>(session.fold().getPausedLocomotives());
        }

        boolean pauses(String name)
        {
            return paused().contains(name);
        }
    }

    /**
     * A fold takes the paused trains BY TRAIN and never replaces the setup's list (OB-343): the trains the railway
     * gained or lost against the record are applied to the setup's own, so what the setup lists that the railway and
     * the record do not have stays, and a record with no list at all is every train gained.
     *
     * MUTATION: put the railway's whole list in the setup in a fold, and this fails.
     */
    @Test
    public void testAFoldTakesThePausedListByTrain() throws Exception
    {
        HisSetup setup = new HisSetup();

        MarklinLocomotive train = model.getLocByName(SETUP_TRAIN);

        // THE SETUP LISTS A NAME the railway and the record do not have
        setup.session.fold().setLocomotivesPaused(Collections.singletonList("Zz Ghost Train"), true);

        assertFalse(setup.asBuilt.has(PAUSED), "precondition: the record has a list of the paused");

        train.setAutonomyPaused(true);

        setup.foldTheSettings();

        assertEquals(setup.paused(), Arrays.asList(SETUP_TRAIN, "Zz Ghost Train"),
            "the fold replaced the setup's list of the paused with the railway's");

        // A TRAIN THE RAILWAY LOSES is taken off, and the rest stays
        train.setAutonomyPaused(false);

        setup.foldTheSettings();

        assertEquals(setup.paused(), Collections.singletonList("Zz Ghost Train"),
            "the fold did not take off the train the railway lost, or took off one it did not");

        assertFalse(setup.asBuilt.has(PAUSED), "the record still lists a train the railway has set going");
    }

    /**
     * An edit session's Cancel keeps a card's un-pause (OB-343): the fold's note of a train the railway LOST against
     * the record is taken off the list Cancel puts back.
     *
     * MUTATION: leave a loss out of what Cancel puts back, and this fails.
     */
    @Test
    public void testAnEditSessionsRestoreKeepsACardsUnpause() throws Exception
    {
        HisSetup setup = new HisSetup();
        AutonomySession session = setup.session;

        MarklinLocomotive train = model.getLocByName(SETUP_TRAIN);

        // BUILT PAUSED
        session.fold().setActive(train, false);

        setup.build();

        assertTrue(setup.asBuilt.has(PAUSED), "precondition: the railway was not built paused: " + setup.asBuilt);

        JSONObject opened = session.edits().snapshotSetup();

        try
        {
            session.edits().beginEditSession();

            // A CARD SETS THE TRAIN GOING, folded
            train.setAutonomyPaused(false);

            setup.foldTheSettings();

            assertFalse(setup.pauses(SETUP_TRAIN), "precondition: the fold did not take the train"
                + " off the setup's list");

            session.edits().restoreSetup(opened);

            assertFalse(setup.pauses(SETUP_TRAIN), "Cancel paused again a train a card set going"
                + " while the edit session was open");
        }
        finally
        {
            session.edits().endEditSession();
        }
    }

    /**
     * A fold with no record of how the railway was built takes every setting of the railway's (OB-343): there is
     * nothing to tell what it gained, and an edit session's Cancel keeps all of it.
     *
     * MUTATION: take only the settings that differ from an empty record, or leave the pauses out of what Cancel keeps,
     * and this fails.
     */
    @Test
    public void testAFoldWithNoRecordTakesEverySettingAndCancelKeepsIt() throws Exception
    {
        HisSetup setup = new HisSetup();
        AutonomySession session = setup.session;

        session.fold().setLocomotivesPaused(Collections.singletonList("Zz Ghost Train"), true);

        JSONObject opened = session.edits().snapshotSetup();

        int delay = setup.running.getMinDelay();

        int moved = delay + 1 <= setup.running.getMaxDelay() ? delay + 1 : Math.max(0, delay - 1);

        try
        {
            session.edits().beginEditSession();

            model.getLocByName(SETUP_TRAIN).setAutonomyPaused(true);

            setup.running.setMinDelay(moved);

            session.fold().captureTheRailwaysSettings(setup.running.toJSON(), setup.configuration, null);

            assertEquals(setup.paused(), Collections.singletonList(SETUP_TRAIN), "a fold with"
                + " no record did not make the setup's list the railway's");

            assertEquals(String.valueOf(session.fold().getGlobal("minDelay")), String.valueOf(moved), "a fold with no record did not"
                + " take the setting the railway moved");

            session.edits().restoreSetup(opened);

            assertTrue(setup.pauses(SETUP_TRAIN), "Cancel took back the pause a fold with no"
                + " record took from the railway");

            assertEquals(String.valueOf(session.fold().getGlobal("minDelay")), String.valueOf(moved), "Cancel took back the setting"
                + " a fold with no record took from the railway");
        }
        finally
        {
            session.edits().endEditSession();
        }
    }

    // ------------------------------------------------------------------------------------------- fixtures

    /** Loads a configuration and returns the railway, asserting it built. */
    private static Layout load(String config)
    {
        model.parseAuto(config);

        Layout layout = model.getAutoLayout();

        assertTrue(layout != null && layout.isValid(), "precondition: the ring must build - " + Layout.getLastError());

        return layout;
    }

    /**
     * A station's maximum train length is said once as a configuration loads, by the station's name, however many
     * copies its square builds into (OB-362).
     *
     * MUTATION: log it per copy again, or by the copy's name, and this fails.
     */
    @Test
    public void testAStationsMaximumIsSaidOnceByItsName()
    {
        JSONObject config = new JSONObject(ring(null, null).replace("PT A", "Yard (eastbound)")
            .replace("PT B", "Yard (westbound)"));

        JSONArray points = config.getJSONArray("points");

        for (int i = 0; i < points.length(); i++)
        {
            if (points.getJSONObject(i).getString("name").startsWith("Yard ")) points.getJSONObject(i).put("maxTrainLength", 3);
        }

        logged.clear();

        load(config.toString());

        List<String> lines = loggedStarting(I18n.f("autolayout.infoSetMaxTrainLength", 3, "#"));

        assertEquals(lines, Collections.singletonList(I18n.f("autolayout.infoSetMaxTrainLength", 3, "Yard").trim()),
            "the maximum of Yard's two copies was not said once, by the station's name: " + lines);
    }

    /** Four stations in a ring, every edge both ways, with the two trains on PT A and PT B - their homes. */
    private static String ring(String atA, String atB)
    {
        return ("{'points': [" + station("PT A", 0, atA) + "," + station("PT B", 1, atB) + "," + station("PT C", 2, null)
            + "," + station("PT D", 3, null) + "],'edges': ["
            + twoWay("PT A", "PT B", "PT B", "PT C", "PT C", "PT D", "PT D", "PT A")
            + "],'minDelay': 0,'maxDelay': 0,'defaultLocSpeed': 30}").replace('\'', '"');
    }

    private static String station(String name, int s88Offset, String loc)
    {
        return "{'name': '" + name + "', 'station': true, 's88': " + (S88_BASE + s88Offset)
            + (loc == null ? "" : ", 'loc': {'name': '" + loc + "'}") + "}";
    }

    /** Whether the model logged this line, its leading spaces aside. */
    private static boolean anyLogged(String line)
    {
        return loggedStarting(line).contains(line.trim());
    }

    /** The lines the model logged that start as this one does before its "#", their leading spaces aside. */
    private static List<String> loggedStarting(String sentence)
    {
        String start = sentence.split("#", -1)[0].trim();

        return new ArrayList<>(logged).stream().map(String::trim).filter(line -> line.startsWith(start))
            .collect(Collectors.toList());
    }

    /** The names in a list from a file, or an empty list where there is none. */
    private static List<String> names(JSONArray list)
    {
        return list == null ? new ArrayList<>()
            : list.toList().stream().map(String::valueOf).collect(Collectors.toList());
    }
}
