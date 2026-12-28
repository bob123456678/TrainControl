package ui;

import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelEvent;
import java.security.Permission;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.logging.Handler;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.DiagramTrainKeys;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.MarklinSimpleComponent;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;
import support.Answering;
import support.Components;
import support.DiskState;
import support.LogTap;
import support.MainWindow;
import support.Questions;
import support.Railway;
import support.Reflect;
import support.RunningRoute;
import support.SavedData;
import support.SettingsWindow;
import support.StandingTrain;

/**
 * Location on the Autonomy tab of Locomotive Settings (FR-366): the station picked there is a field of Save, which puts
 * the train down as Control+V on the track diagram does, or takes it off as Delete does, and leaves all or nothing.  On
 * the frozen copies of real setups.
 */
public class testTheLocationInLocomotiveSettings
{
    private static final String LIVE = "live-snapshot", EVERY = "every free station, then off", TYPED = "with a name and a length",
        CUT = "a cut train", FACING = "the facing closed", TAIL = "the tail closed",
        ADDRESS = "no longer on the address of another train", MEMBER = "another train no longer its member",
        NOT_FREE = "loc.ui.errorLocationNotFree", NO_SETUP = "layout.ui.hintNoAutonomyToEdit",
        AN_EDITOR = "autosetup.ui.menuEditorOpen", MEMBERS = "loc.ui.errorLocomotiveEditException";

    /** The farthest sensor a train of five units at Tunnel can have crossed, coming from the north. */
    private static final String CROSSED = "1 - Main 12,7";

    private static String shown;
    private static Railway opened;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static JSONObject asFound;

    private Locomotive train;
    private Locomotive other;
    private String name;
    private TileKey square;
    private TileKey to;

    /** The railway of this row, opened if another one was, everything on it as it was found. */
    @BeforeMethod
    public void theRailway(Object[] row) throws Exception
    {
        final String scenario = row.length > 0 && row[0].toString().startsWith("saved-by") ? row[0].toString() : LIVE;

        if (!scenario.equals(shown))
        {
            closeTheRailway();

            opened = Railway.open(scenario);
            shown = scenario;
            model = opened.model;
            ui = opened.ui;
            session = opened.session();
            Components.settle();
            prepare();
            asFound = session.edits().snapshotSetup();
            theTrains();
        }

        asFound();
    }

    /** The train of the claims, on the live railway one that can turn, and another. */
    private void theTrains()
    {
        train = null;

        for (Point point : model.getAutoLayout().getPoints())
        {
            Locomotive there = point.getCurrentLocomotive();
            TileKey at = there == null ? null : session.getStationIndex().squareOf(point);

            if (at == null) continue;

            if (train != null || LIVE.equals(shown) && session.trains().facingChoices(at).size() != 2) other = there;
            else
            {
                train = there;
                square = at;
            }
        }

        assertNotNull(train, "precondition: no train of " + shown + " stands on such a square");
        name = train.getName();
    }

    /**
     * What the frozen copy lacks: a train standing where it has none, and stations that ask both the side the tail came in
     * by and the facing: where trains may turn, they may come from every side.
     */
    private static void prepare() throws Exception
    {
        StandingTrain.reloadWithoutFolding(ui, session.getStore().getActiveConfiguration());

        if (session.trains().tilesWithALocomotive().isEmpty())
        {
            String first = model.getLocList().get(0);

            StandingTrain.standOn(model, session, first, session.stations().allStations().stream()
                .filter(at -> ui.canTrainLandOn(first, at)).findFirst().get());
        }

        Components.run(() ->
        {
            for (TileKey at : session.stations().mayTurnTiles())
            {
                if (session.getStore().isStation(at)) session.stations().setBarredArrivals(at, Collections.<Side>emptySet());
            }
        });
    }

    /** Every train back on the railway and in the saved setup as it was found, none cut, this one with its name and no length. */
    private void asFound() throws Exception
    {
        if (!train.getName().equals(name)) model.renameLoc(train.getName(), name);

        MainWindow.answerThePlacement(null, null, null);
        Components.run(() ->
        {
            session.edits().restoreSetup(asFound);
            session.saveOrLog(model);
            Reflect.set(DiagramTrainKeys.class, ui.diagramLocGestures(), "held", null);
        });
        StandingTrain.reloadWithoutFolding(ui, session.getStore().getActiveConfiguration());
        assertNotNull(model.getAutoLayoutIfLoaded(), "precondition: the configuration did not load");
        Components.run(() -> train.setTrainLength(0));
    }

    @AfterMethod(alwaysRun = true)
    public void putBack() throws Exception
    {
        if (train == null) return;

        RunningRoute.aRouteRuns(ui, false);
        MainWindow.setEditorOnItsWay(ui, false);
        MainWindow.setSession(ui, session);
        Questions.closeAll();
        SettingsWindow.closeIfOpen();
        ((MarklinLocomotive) train).setLinkedLocomotives(Collections.<String, Double>emptyMap());
    }

    @AfterClass(alwaysRun = true)
    public static void closeTheRailway() throws Exception
    {
        if (opened != null) opened.close();

        opened = null;
        shown = null;
    }

    // ---------------------------------------------------------------- the window

    /** Opens the tab, its once-a-second look stopped so that a claim says when the window looks. */
    private void open() throws Exception
    {
        assertTrue(SettingsWindow.open(ui, train, LocomotiveSettingsWindow.Tab.AUTONOMY, null));
        assertNotNull(SettingsWindow.awaited(), "the window is not on screen");
        SettingsWindow.stopTheWatch();
    }

    private static JComboBox<?> location()
    {
        return SettingsWindow.part("autonomy.location", JComboBox.class);
    }

    private static String says()
    {
        return Components.onTheEventThread(() -> location().getSelectedItem().toString());
    }

    private static List<String> listed()
    {
        return Components.onTheEventThread(() ->
        {
            List<String> out = new ArrayList<>();

            for (int i = 0; i < location().getItemCount(); i++) out.add(location().getItemAt(i).toString());

            return out;
        });
    }

    private static String called(TileKey at)
    {
        return at == null ? I18n.t("loc.ui.settingsNotOnDiagram") : session.stations().describeTile(at);
    }

    /** Chooses a place in the list, by the words it has there. */
    private static void pick(String place)
    {
        int at = listed().indexOf(place);

        assertTrue(at >= 0, "the list has no " + place + ": " + listed());

        Components.run(() -> location().setSelectedIndex(at));
    }

    private void typeANameAndALength()
    {
        SettingsWindow.type("settings.name", name + " x");
        Components.run(() -> SettingsWindow.part("autonomy.length", JSpinner.class).setValue(5));
    }

    /** Presses Save, which closes the window, or says once over it why not; what was said. */
    private static List<String> save(boolean closes) throws Exception
    {
        final LocomotiveSettingsWindow window = SettingsWindow.showing();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            SettingsWindow.press(SettingsWindow.save());
            answering.awaitAsked(closes ? 0 : 1, 8000);
            Questions.awaitAnswered();
            assertEquals(SettingsWindow.closes(closes ? 8000 : 0), closes, "the window closed; said: " + answering.asked());
            Components.settle();
            assertEquals(answering.questions().size(), closes ? 0 : 1, "said: " + answering.asked());

            for (Answering.Question question : answering.questions()) assertEquals(question.owner, window, "over: " + question.message);

            return answering.asked();
        }
    }

    // ---------------------------------------------------------------- the railway

    /** The free stations the railway takes this train on. */
    private List<TileKey> free(Predicate<TileKey> like)
    {
        return session.stations().allStations().stream().filter(at -> !at.equals(square) && session.trains().isEmpty(at)
            && ui.canTrainLandOn(name, at) && like.test(at)).collect(Collectors.toList());
    }

    private static boolean ordinary(TileKey at)
    {
        return !session.stations().isMayTurn(at);
    }

    /** Where both ways can be asked for: the side the tail came in by, and the facing. */
    private static boolean asksBoth(TileKey at)
    {
        return session.stations().isMayTurn(at) && session.stations().unbarredArrivalSides(at).size() > 1
            && new HashSet<>(session.stations().facingsFor(at).values()).size() > 1;
    }

    /** Where a train of five units can lie on more than one road. */
    private static boolean tunnel(TileKey at)
    {
        return "Tunnel".equals(session.getStore().getPointName(at));
    }

    private static void moveElsewhere(Locomotive moving, TileKey at)
    {
        Components.run(() ->
        {
            Point copy = ui.stationCaptions().getAutonomyPointForTile(at);

            assertTrue(model.getAutoLayout().moveLocomotive(moving.getName(), copy.getName(), false, true));
            session.trains().placeLocomotive(at, moving.getName());
            session.saveOrLog(model);
        });
    }

    /**
     * Everything a placement leaves: each Point with its train, side, road and home, every caption, the setup and its
     * saved files, whether something is unsaved, the cut train, and the train's own name, length and address.
     */
    private Map<String, Object> left() throws Exception
    {
        Components.settle();

        Map<String, Object> out = new TreeMap<>(DiskState.setup(opened.sandbox.getFolder()));

        Components.run(() ->
        {
            for (Point point : model.getAutoLayout().getPoints()) out.put("point " + point.getName(), point.toJSON().toString());

            for (TileKey at : session.stations().allStations())
            {
                out.put("caption " + called(at) + " " + at, String.valueOf(ui.stationCaptions().autonomyCaptionTextAt(at)));
            }

            out.put("setup", session.edits().snapshotSetup().toString());
            out.put("unsaved", session.isDirty());
            out.put("cut", String.valueOf(MainWindow.cutTrain(ui)));
            out.put("train", train.getName() + " " + train.getTrainLength() + " " + train.getAddress() + " " + train.getDecoderType());
        });

        return out;
    }

    private static void assertSame(Map<String, Object> now, Map<String, Object> was, String what)
    {
        assertEquals(Stream.concat(was.keySet().stream(), now.keySet().stream())
            .filter(each -> !Objects.equals(was.get(each), now.get(each)))
            .collect(Collectors.toCollection(TreeSet::new)).toString(), "[]", what + ": not the same");
    }

    // ---------------------------------------------------------------- a Save that goes through

    @DataProvider(name = "placed")
    public Object[][] placed()
    {
        return new Object[][] {{LIVE, EVERY}, {LIVE, TYPED}, {LIVE, CUT}, {LIVE, ADDRESS}, {LIVE, MEMBER},
            {LIVE, FACING}, {LIVE, TAIL}, {"saved-by-3-1-0", EVERY}, {"saved-by-3-1-6", EVERY}};
    }

    /**
     * Save leaves, to the byte, what saving the other fields and then Control+V does, or Delete, with the same answers: at
     * every free station of three frozen setups; with a new name and a length in the same Save, which counts for the
     * question how far back the tail lies; for a train cut with Control+X, which both let go of; for one that could not
     * stand beside another train before this Save, which leaves the other where it is; and with a question closed.
     *
     * MUTATION: in `TrainControlUI.placeTrain`, place with `keepHeading`, or take off with `cut`; leave `forgetCut` out of
     * `DiagramTrainKeys.place`; or place right after `mayPlace` in `LocomotiveSettingsWindow.write`; and this fails.
     */
    @Test(dataProvider = "placed", timeOut = 540000)
    public void testSaveLeavesWhatTheDiagramsKeysLeave(String setup, String what) throws Exception
    {
        final boolean every = what.equals(EVERY), typed = what.equals(TYPED) || what.equals(TAIL), cut = what.equals(CUT),
            apart = what.equals(ADDRESS) || what.equals(MEMBER), stays = what.equals(FACING);
        final List<TileKey> places = free(every ? at -> true : typed ? testTheLocationInLocomotiveSettings::tunnel
            : stays ? testTheLocationInLocomotiveSettings::asksBoth : testTheLocationInLocomotiveSettings::ordinary);

        assertFalse(places.isEmpty(), "precondition: " + setup + " has no such free station");
        if (every) places.add(null);

        for (TileKey at : every ? places : places.subList(0, 1))
        {
            Map<String, Object> byKeys = null;

            for (boolean keys : new boolean[] {true, false})
            {
                asFound();

                if (typed) MainWindow.answerThePlacement("N", Side.S, what.equals(TAIL) ? TailCrossedPrompt.DISMISSED : CROSSED);
                else if (at != null && !cut) answered(at);

                // An answer that is not offered closes the question
                if (stays) MainWindow.answerThePlacement(session.stations().unbarredArrivalSides(at).iterator()
                    .next().name(), Stream.of(Side.values()).filter(side -> !session.stations().facingsFor(at)
                    .containsValue(side)).findFirst().get(), null);

                if (cut) assertEquals(MainWindow.keyOver(ui, square, KeyEvent.VK_X, true), Boolean.TRUE);
                if (cut) assertEquals(MainWindow.cutTrain(ui), train, "precondition: Control+X cut nothing");

                final int address = train.getAddress();
                final Locomotive.decoderType type = train.getDecoderType();

                if (apart) assertEquals(MainWindow.keyOver(ui, square, KeyEvent.VK_DELETE, false), Boolean.TRUE);
                if (what.equals(ADDRESS)) model.changeLocAddress(name, other.getAddress(), other.getDecoderType());
                if (what.equals(MEMBER)) assertEquals(((MarklinLocomotive) train).setLinkedLocomotives(
                    Collections.singletonMap(other.getName(), 1.0)), 1, "precondition: no member was linked");

                if (typed || apart || !keys)
                {
                    open();
                    if (typed) typeANameAndALength();
                    if (what.equals(ADDRESS)) Components.select(SettingsWindow.part("settings.decoder", JComboBox.class), type);
                    if (what.equals(ADDRESS)) SettingsWindow.type("settings.address", "" + address);
                    if (what.equals(MEMBER)) Components.run(() -> Components.all(SettingsWindow.showing(), JCheckBox.class,
                        box -> other.getName().equals(box.getText())).get(0).doClick());
                    if (cut) assertEquals(says(), called(null), "a cut train still stands somewhere");
                    if (!keys) pick(called(at));

                    save(true);
                }

                if (keys) byTheKeys(at);

                assertEquals(session.trains().squareOfTrain(train.getName()), stays ? square : at, "keys: " + keys);

                Map<String, Object> now = left();

                if (apart) assertNotNull(model.getAutoLayout().getLocomotiveLocation(other), other.getName() + " was put off");
                if (keys) byKeys = now;
                else assertSame(now, byKeys, called(at));
            }
        }
    }

    @DataProvider(name = "doors")
    public Object[][] doors()
    {
        final Components.Action x = () -> SettingsWindow.cancel().doClick(), another = () -> openFor(other),
            exit = () -> SettingsWindow.showing().maySettleBeforeExit();

        return new Object[][] {{"X", x, false}, {"another locomotive", another, true}, {"the exit", exit, false}};
    }

    private static boolean openFor(Locomotive each)
    {
        return ui.openLocomotiveSettings(each, LocomotiveSettingsWindow.Tab.AUTONOMY, null);
    }

    /**
     * Save, answered to the question about unsaved changes, places the train too, once the window is closed or shows the
     * other locomotive: what is typed there while the placement's own question waits on the diagram stays.
     *
     * MUTATION: leave `place` out of `LocomotiveSettingsWindow.settleUnsaved`, or run it in
     * `settleUnsaved` at once, and this fails.
     */
    @Test(dataProvider = "doors", timeOut = 180000)
    public void testSaveOnTheWayOutPlacesTheTrain(String door, Components.Action leave, boolean stays) throws Exception
    {
        to = free(testTheLocationInLocomotiveSettings::tunnel).get(0);
        MainWindow.showPage(ui, to.getPage());
        Components.run(() -> train.setTrainLength(5));
        open();
        pick(called(to));
        MainWindow.answerThePlacement("N", Side.S, null);
        LocomotiveSettingsWindow.unsavedAnswerForTest = 0;

        try
        {
            SwingUtilities.invokeLater(() -> Components.run(leave));
            assertTrue(Components.waitFor(() -> !MainWindow.sensorsLitForTheTail().isEmpty(), 10000), "no question on the diagram");
        }
        finally
        {
            LocomotiveSettingsWindow.unsavedAnswerForTest = null;
        }

        assertEquals(session.trains().squareOfTrain(name), to);
        assertEquals(SettingsWindow.showing() == null ? null : SettingsWindow.showing().getLocomotive(), stays ? other : null);

        final Locomotive next = model.getLocByName(StandingTrain.standingNowhere(model, session));

        assertTrue(Components.onTheEventThread(() -> openFor(next)), "no other locomotive's settings open meanwhile");
        SettingsWindow.type("settings.name", name + " x");
        LocomotiveSettingsWindow.unsavedAnswerForTest = 2;

        try
        {
            Questions.closeAll();
        }
        finally
        {
            LocomotiveSettingsWindow.unsavedAnswerForTest = null;
        }

        assertEquals(SettingsWindow.showing().getLocomotive(), next, "the answer closed or turned the window");
        assertEquals(Components.onTheEventThread(() -> SettingsWindow.part("settings.name", javax.swing.JTextField.class).getText()),
            name + " x", "what was typed is gone");
    }

    /**
     * TrainControl closed a second time, while the tail question of the first close waits on the diagram, ends with its data
     * saved once and the name, the length and the train's new place in the files, and an answer after that saves nothing
     * more.  Looked at inside `System.exit`, from which the event thread never returns.
     *
     * MUTATION: leave `place()` out of `LocomotiveSettingsWindow.maySettleBeforeExit`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testASecondCloseWhileTheQuestionWaitsSavesAllOnce() throws Exception
    {
        final SavedData found = SavedData.take();
        final List<String> said = Collections.synchronizedList(new ArrayList<>()), left = new ArrayList<>();
        final Handler tap = LogTap.messagesInto(said);
        final Logger log = Logger.getLogger(MarklinControlStation.class.getName());

        to = free(testTheLocationInLocomotiveSettings::tunnel).get(0);
        MainWindow.showPage(ui, to.getPage());
        open();
        typeANameAndALength();
        pick(called(to));
        MainWindow.answerThePlacement("N", Side.S, null);
        LocomotiveSettingsWindow.unsavedAnswerForTest = 0;
        log.addHandler(tap);
        System.setSecurityManager(new SecurityManager()
        {
            @Override
            public void checkExit(int status)
            {
                if (left.isEmpty()) left.addAll(whatTheExitLeaves(said));

                throw new SecurityException("no exit in a test");
            }

            @Override
            public void checkPermission(Permission permission)
            {
            }
        });

        try
        {
            SwingUtilities.invokeLater(testTheLocationInLocomotiveSettings::closeTrainControl);
            assertTrue(Components.waitFor(() -> !MainWindow.sensorsLitForTheTail().isEmpty(), 10000), "no question on the diagram");
            assertEquals(left.toString(), "[]", "the first close did not wait for the answer");
            Components.run(testTheLocationInLocomotiveSettings::closeTrainControl);
        }
        finally
        {
            Components.settle();
            System.setSecurityManager(null);
            log.removeHandler(tap);
            LocomotiveSettingsWindow.unsavedAnswerForTest = null;
            closeTheRailway();
            found.putBack();
        }

        assertEquals(left, Arrays.asList("answered: false", "saves: 1", "length: 5", "at: " + to.getPage() + ":" + to.getX() + "," + to.getY()));
    }

    private static void closeTrainControl()
    {
        try
        {
            MainWindow.call(ui, "WindowClosed", (Object) null);
        }
        catch (SecurityException refused)
        {
            // The exit of the test's own guard
        }
    }

    /** How often the database was saved, an answer waiting for a second, and what the files say of the renamed train. */
    private List<String> whatTheExitLeaves(List<String> said)
    {
        final List<String> out = new ArrayList<>();

        try
        {
            final CountDownLatch answered = new CountDownLatch(1);

            SwingUtilities.invokeLater(() ->
            {
                Components.run(Questions::closeAll);
                answered.countDown();
            });
            out.add("answered: " + answered.await(1, TimeUnit.SECONDS));
            out.add("saves: " + said.stream().filter(each -> LogTap.says(each, "log.savingDatabaseState")).count());

            for (MarklinSimpleComponent each : model.restoreState(Util.dataPath(MarklinControlStation.DATA_FILE_NAME)))
            {
                if (each.getName().equals(name + " x")) out.add("length: " + each.getTrainLength());
            }

            JSONObject points = new JSONObject(DiskState.setup(opened.sandbox.getFolder())
                .get("configuration-" + session.getStore().getActiveConfiguration() + ".json")).getJSONObject("points");

            for (String each : points.keySet())
            {
                JSONObject there = points.getJSONObject(each).optJSONObject("loc");

                if (there != null && there.optString("name").startsWith(name)) out.add("at: " + each);
            }
        }
        catch (Exception e)
        {
            out.add("" + e);
        }

        return out;
    }

    /** The questions of a placement there answered: the side it came in by last offered, facing the first way it can. */
    private static void answered(TileKey at)
    {
        List<Side> sides = session.stations().unbarredArrivalSides(at);

        MainWindow.answerThePlacement(sides.isEmpty() ? null : sides.get(sides.size() - 1).name(),
            session.stations().facingsFor(at).values().stream().findFirst().orElse(null), null);
    }

    /** Control+V of this train there, or Delete over it. */
    private void byTheKeys(TileKey at) throws Exception
    {
        if (at == null) assertEquals(MainWindow.keyOver(ui, square, KeyEvent.VK_DELETE, false), Boolean.TRUE);
        else
        {
            if (ui.getActiveLoc() != train) Components.run(() -> ui.mapLocToCurrentButton(train.getName()));

            assertTrue(Components.waitFor(() -> ui.getActiveLoc() == train, 10000), "precondition: " + name + " is not active");
            assertEquals(MainWindow.keyOver(ui, at, KeyEvent.VK_V, true), Boolean.TRUE);
        }
    }

    /**
     * Another train that is cut stays cut, where Control+V would let go of it.
     *
     * MUTATION: let go of any cut train in `DiagramTrainKeys.place`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAnotherCutTrainStaysCut() throws Exception
    {
        assertEquals(MainWindow.keyOver(ui, session.trains().squareOfTrain(other.getName()), KeyEvent.VK_X, true), Boolean.TRUE);
        open();
        pick(called(free(testTheLocationInLocomotiveSettings::ordinary).get(0)));
        save(true);
        assertEquals(MainWindow.cutTrain(ui), other, "placing " + name + " let go of " + other.getName());
    }

    // ---------------------------------------------------------------- a Save that does not

    @DataProvider(name = "stopped")
    public Object[][] stopped()
    {
        final Predicate<TileKey> one = testTheLocationInLocomotiveSettings::ordinary;
        final Components.Action moved = () -> moveElsewhere(other, to), anEditor = () -> MainWindow.setEditorOnItsWay(ui, true),
            noStation = this::noStation, aRoute = () -> RunningRoute.aRouteRuns(ui, true),
            takenName = () -> SettingsWindow.type("settings.name", other.getName()), members = this::aMultiUnitWithMembers;

        return new Object[][]
        {
            {"another train", one, moved, NOT_FREE},
            {"a page edit", one, noStation, NOT_FREE},
            {"a route", one, aRoute, ControlHints.NO_EDITS_WHILE_RUNNING},
            {"an editor", one, anEditor, AN_EDITOR},
            {"an editor, taking it off", null, anEditor, AN_EDITOR},
            {"a taken name", one, takenName, "loc.ui.errorLocomotiveAlreadyExists"},
            {"a multi-unit with members", one, members, MEMBERS},
        };
    }

    private void noStation()
    {
        session.getStore().setStation(to, false);
        session.saveOrLog(model);
    }

    private void aMultiUnitWithMembers()
    {
        assertEquals(((MarklinLocomotive) train).setLinkedLocomotives(Collections.singletonMap(
            StandingTrain.standingNowhere(model, session), 1.0)), 1, "precondition: no member was linked");
        Components.select(SettingsWindow.part("settings.decoder", JComboBox.class), Locomotive.decoderType.MULTI_UNIT);
        SettingsWindow.type("settings.address", "77");
    }

    /**
     * Whatever stops a Save leaves everything as it was, the train, the name and the length of the same Save included, says
     * why, and leaves the window open with what was typed.
     *
     * MUTATION: leave the editor or `mayStandAt` out of `AutonomyTab.mayPlace`, or `mayPlace` out of
     * `LocomotiveSettingsWindow.write`, or place right after it there; and its row fails.
     */
    @Test(dataProvider = "stopped", timeOut = 180000)
    public void testAStoppedSaveLeavesAllAsItWas(String what, Predicate<TileKey> where, Components.Action before, String said)
        throws Exception
    {
        to = where == null ? null : free(where).get(0);

        open();
        pick(called(to));
        typeANameAndALength();
        Components.run(before);

        final Map<String, Object> was = left();

        assertEquals(save(false).get(0).replaceAll("\\s+", " "), I18n.f(said, said.equals(NOT_FREE) ? called(to)
            : said.equals(MEMBERS) ? I18n.t("loc.changeToMultiUnitNotAllowed") : other.getName()).replaceAll("\\s+", " "));

        assertSame(left(), was, what);
        assertEquals(says(), called(to), "the pick is gone");
        assertEquals(Components.onTheEventThread(() -> SettingsWindow.part("autonomy.length", JSpinner.class).getValue()),
            (Object) 5, "the length typed is gone");
        assertTrue(SettingsWindow.saveIsLit(), "Save is gray with the pick still waiting");
    }

    // ---------------------------------------------------------------- a pick that waits

    /**
     * A place picked changes nothing until Save.  It lights Save, holds a run back and grays Change Direction, until the
     * train's own station is picked again; it stays when the train is moved elsewhere, until that is where it was to go;
     * and Cancel lets go of it, as the X and Escape do (`testTheXAndEscapeAskAboutTypingNotSaved`).  The mouse wheel over
     * the closed box picks nothing.
     *
     * MUTATION: have the box's listener press Save; leave the pick out of `AutonomyTab.isDirty` or `followFacing`; or show
     * `here` over `picked` in `fillLocation`; and this fails.
     */
    @Test(timeOut = 180000)
    public void testAPickWaitsForSave() throws Exception
    {
        final List<TileKey> places = free(testTheLocationInLocomotiveSettings::ordinary);
        final String first = called(places.get(0)), second = called(places.get(1));
        Map<String, Object> was = left();

        open();

        final JButton turn = SettingsWindow.part("autonomy.turn", JButton.class);

        Components.run(() -> location().dispatchEvent(new MouseWheelEvent(location(), MouseWheelEvent.MOUSE_WHEEL, 0, 0, 5, 5,
            0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1)));
        assertEquals(says(), called(square), "the wheel over the closed box picked another place");

        for (boolean waits : new boolean[] {true, false})
        {
            pick(waits ? first : called(square));
            assertEquals(SettingsWindow.saveIsLit(), waits, "Save");
            assertEquals(SettingsWindow.showing().holdsUnsavedAutonomyWork(), waits, "a run held back");
            assertEquals(Components.onTheEventThread(turn::isEnabled), Boolean.valueOf(!waits), "Change Direction");
            assertEquals(Components.onTheEventThread(turn::getToolTipText),
                TooltipText.wrapped(I18n.t(waits ? "loc.ui.settingsSaveLocationFirst" : "autosetup.ui.hintFacing")));
        }

        pick(first);
        assertSame(left(), was, "a pick alone");

        for (TileKey at : Arrays.asList(places.get(1), places.get(0)))
        {
            moveElsewhere(train, at);
            SettingsWindow.tick();
            assertEquals(says(), first, "a move elsewhere took the place of the pick");
        }

        assertFalse(SettingsWindow.saveIsLit(), "the train stands at the place picked and Save is still lit");

        was = left();
        pick(second);
        SettingsWindow.cancelDiscarding();
        assertTrue(SettingsWindow.closes(8000), "Cancel did not close the window");
        assertSame(left(), was, "a pick canceled");
    }

    @DataProvider(name = "gray")
    public Object[][] gray()
    {
        final Components.Action route = () -> RunningRoute.aRouteRuns(ui, true), noRoute = () -> RunningRoute.aRouteRuns(ui, false),
            editor = () -> MainWindow.setEditorOnItsWay(ui, true), noEditor = () -> MainWindow.setEditorOnItsWay(ui, false),
            noRailway = () -> model.clearAutoLayout(), noSetup = () -> MainWindow.setSession(ui, null),
            railway = () -> StandingTrain.reloadWithoutFolding(ui, session.getStore().getActiveConfiguration()),
            setup = () -> MainWindow.setSession(ui, session);

        return new Object[][]
        {
            {"a route", route, noRoute, ControlHints.NO_EDITS_WHILE_RUNNING},
            {"an editor", editor, noEditor, AN_EDITOR},
            {"no railway", noRailway, railway, NO_SETUP},
            {"no setup", noSetup, setup, NO_SETUP},
        };
    }

    /**
     * The box is gray with its reason, and its open list closed, while a run or a route holds the setup, an editor is open
     * or on its way, or no configuration is loaded, and is live again after.  A place picked waits, but not where nothing
     * is loaded: Save could only refuse it.
     *
     * MUTATION: leave this case's question out of `AutonomyTab.followLocation`, or `hidePopup`, and its row fails; keep the
     * pick with nothing loaded, and the two last rows do.
     */
    @Test(dataProvider = "gray", timeOut = 180000)
    public void testTheBoxIsGrayWithItsReason(String state, Components.Action begins, Components.Action ends, String reason)
        throws Exception
    {
        open();
        assertTrue(Components.onTheEventThread(location()::isEnabled), "precondition: gray from the start");
        assertNull(Components.onTheEventThread(location()::getToolTipText), "a whole name needs no tooltip");

        final String place = called(free(testTheLocationInLocomotiveSettings::ordinary).get(0));

        pick(place);
        Components.run(() -> location().showPopup());
        assertTrue(Components.onTheEventThread(location()::isPopupVisible), "precondition: the list did not open");

        begins.run();
        SettingsWindow.tick();

        assertFalse(Components.onTheEventThread(location()::isEnabled), "the box is live with " + state);
        assertFalse(Components.onTheEventThread(location()::isPopupVisible), "the list stays open with " + state);
        assertEquals(says().equals(place), !reason.equals(NO_SETUP), "the pick with " + state);
        assertEquals(Components.onTheEventThread(location()::getToolTipText), TooltipText.wrapped(I18n.t(reason)));

        ends.run();
        Components.settle();
        SettingsWindow.tick();
        assertTrue(Components.onTheEventThread(location()::isEnabled), "the box stays gray after " + state);
    }

    // ---------------------------------------------------------------- the list

    /**
     * The list holds "Not on the track diagram", the station the train is at and every free station the railway takes it
     * on, never one another train is on, on the railway or in the setup alone; and follows the railway while it is closed.
     *
     * MUTATION: leave `isEmpty` or `canTrainLandOn` out of `AutonomyTab.mayStandAt`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheListHoldsThePlacesItMayStandAt() throws Exception
    {
        to = free(at -> true).get(0);
        open();
        assertListed(session.trains().squareOfTrain(other.getName()));

        moveElsewhere(other, to);
        assertListed(to);

        // In the setup alone, as a train the railway has no place for
        Components.run(() -> model.getAutoLayout().getLocomotiveLocation(other).setLocomotive(null));
        assertListed(to);

        // Renamed since the railway was built, which holds no place of that name
        final TileKey stale = free(at -> true).get(0);

        Components.run(() -> session.stations().setPointName(stale, "Renamed"));
        assertListed(to, stale);
    }

    /** The list is "Not on the track diagram", then by name the train's own station and each no train is on, without these. */
    private void assertListed(TileKey... notThese)
    {
        SettingsWindow.tick();

        Set<TileKey> taken = new HashSet<>(Arrays.asList(notThese));

        for (Point point : model.getAutoLayout().getPoints())
        {
            if (point.getCurrentLocomotive() != null) taken.add(session.getStationIndex().squareOf(point));
        }

        List<String> expected = session.stations().allStations().stream()
            .filter(at -> at.equals(square) || !taken.contains(at) && ui.canTrainLandOn(name, at))
            .map(at -> called(at)).sorted(String.CASE_INSENSITIVE_ORDER).collect(Collectors.toList());

        expected.add(0, called(null));
        assertEquals(listed().toString(), expected.toString(), "without " + Arrays.toString(notThese));
    }

    /**
     * Two stations of one name on two pages carry their page, the pick stays with its square, and Save goes to that one.
     *
     * MUTATION: leave the page out of `AutonomyTab.nameOf`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTwoStationsOfOneNameAreToldApart() throws Exception
    {
        final TileKey one = free(testTheLocationInLocomotiveSettings::ordinary).get(0);
        final TileKey two = free(at -> ordinary(at) && !at.getPage().equals(one.getPage())).get(0);
        final String page = "autosetup.ui.whyStationOnPage", second = I18n.f(page, called(one), two.getPage());

        Components.run(() ->
        {
            session.stations().setPointName(two, called(one));
            ui.rebuildRunningLayoutFromSetup();
        });
        Components.settle();
        open();

        assertTrue(listed().contains(I18n.f(page, called(one), one.getPage())), "" + listed());
        assertFalse(listed().contains(called(one)), "a name two stations have stands alone in the list");

        pick(second);
        SettingsWindow.tick();
        assertEquals(says(), second);
        save(true);
        assertEquals(session.trains().squareOfTrain(name), two, "the train went to the other station of that name");
    }
}
