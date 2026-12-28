package ui;

import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JSpinner;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.StandingTrains;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.DiskState;
import support.EditorWindow;
import support.Keys;
import support.MainWindow;
import support.Questions;
import support.Railway;
import support.RunningRoute;
import support.SettingsWindow;
import support.StandingTrain;

/**
 * Location on the Autonomy tab of Locomotive Settings (FR-366): the station picked there is a field of Save, which puts
 * the train down as Control+V on the track diagram does, or takes it off as Delete does, and leaves all or nothing.  On
 * the frozen copies of real setups.
 */
public class testTheLocationInLocomotiveSettings
{
    private static final int CONTROL_V = java.awt.event.KeyEvent.VK_V, CONTROL_X = java.awt.event.KeyEvent.VK_X,
        DELETE = java.awt.event.KeyEvent.VK_DELETE;

    private static String shown;
    private static Railway opened;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static JSONObject asFound;

    private Locomotive train;
    private String name;
    private int length;
    private TileKey square;

    /** The railway with its trains as the frozen copy has them, saved; opened if another one was. */
    private static void use(String scenario) throws Exception
    {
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
        }

        asFound();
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
            String train = model.getLocList().get(0);

            for (TileKey at : session.stations().allStations())
            {
                if (session.trains().tilesWithALocomotive().isEmpty() && ui.canTrainLandOn(train, at)) answeredBy(at, () ->
                    ui.diagramLocGestures().place(model.getLocByName(train), at, ui.stationCaptions().getAutonomyPointForTile(at), false));
            }
        }

        for (TileKey at : session.stations().mayTurnTiles())
        {
            if (session.getStore().isStation(at)) Components.run(() -> session.stations().setBarredArrivals(at, Collections.<Side>emptySet()));
        }
    }

    private static void answeredBy(TileKey at, Components.Action doing)
    {
        answered(at);
        Components.run(doing);
        MainWindow.answerThePlacement(null, null, null);
    }

    /** Every train back on the railway and in the saved setup as it was found, and none cut. */
    private static void asFound() throws Exception
    {
        MainWindow.answerThePlacement(null, null, null);
        Components.run(() ->
        {
            session.edits().restoreSetup(asFound);
            session.saveOrLog(model);
            support.Reflect.set(org.traincontrol.gui.autonomy.DiagramTrainKeys.class, ui.diagramLocGestures(), "held", null);
        });
        StandingTrain.reloadWithoutFolding(ui, session.getStore().getActiveConfiguration());
        assertNotNull(model.getAutoLayoutIfLoaded(), "precondition: the configuration did not load");
    }

    @AfterClass(alwaysRun = true)
    public static void closeTheRailway() throws Exception
    {
        if (opened != null) opened.close();

        opened = null;
        shown = null;
    }

    @BeforeMethod
    public void aStandingTrain() throws Exception
    {
        use("live-snapshot");
        theTrain(at -> session.trains().facingChoices(at).size() == 2);
    }

    /** The first train standing on a square like this one, as this claim's. */
    private void theTrain(Predicate<TileKey> like)
    {
        train = null;

        for (Point point : model.getAutoLayout().getPoints())
        {
            TileKey at = point.getCurrentLocomotive() == null ? null : session.getStationIndex().squareOf(point);

            if (train != null || at == null || !like.test(at)) continue;

            train = point.getCurrentLocomotive();
            square = at;
        }

        assertNotNull(train, "precondition: no train of " + shown + " stands on such a square");

        name = train.getName();
        length = train.getTrainLength() == null ? 0 : train.getTrainLength();
    }

    @AfterMethod(alwaysRun = true)
    public void putBack() throws Exception
    {
        if (ui == null) return;

        MainWindow.answerThePlacement(null, null, null);
        Questions.closeAll();
        SettingsWindow.closeIfOpen();

        if (train == null) return;
        if (!train.getName().equals(name)) model.renameLoc(train.getName(), name);

        train.setTrainLength(length);
    }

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

    private static String off()
    {
        return I18n.t("loc.ui.settingsNotOnDiagram");
    }

    private static String called(TileKey at)
    {
        return at == null ? off() : session.stations().describeTile(at);
    }

    /** Chooses a place in the list, by the words it has there. */
    private static void pick(String place)
    {
        int at = listed().indexOf(place);

        assertTrue(at >= 0, "the list has no " + place + ": " + listed());

        Components.run(() -> location().setSelectedIndex(at));
    }

    private static void pick(TileKey at)
    {
        pick(called(at));
    }

    private static void typeLength(int units)
    {
        Components.run(() -> SettingsWindow.part("autonomy.length", JSpinner.class).setValue(units));
    }

    /** Presses Save, which closes the window. */
    private static void save()
    {
        SettingsWindow.press(SettingsWindow.save());
        assertTrue(SettingsWindow.closes(8000), "Save did not go through");
        Components.settle();
    }

    /** A free station the railway takes this train on, other than the ones given. */
    private TileKey free(Predicate<TileKey> like, TileKey... but)
    {
        for (TileKey at : session.stations().allStations())
        {
            if (!Arrays.asList(but).contains(at) && !at.equals(square) && session.trains().isEmpty(at)
                && ui.canTrainLandOn(name, at) && like.test(at)) return at;
        }

        throw new AssertionError("precondition: " + shown + " has no such free station");
    }

    private static boolean ordinary(TileKey at)
    {
        return !session.stations().isMayTurn(at);
    }

    /** Where both ways can be asked for: the side the tail came in by, and the facing. */
    private static boolean asksBoth(TileKey at)
    {
        return session.stations().isMayTurn(at) && session.stations().unbarredArrivalSides(at).size() > 1
            && new java.util.HashSet<>(session.stations().facingsFor(at).values()).size() > 1;
    }

    private static void moveElsewhere(Locomotive other, TileKey to)
    {
        Components.run(() ->
        {
            Point copy = ui.stationCaptions().getAutonomyPointForTile(to);

            assertTrue(model.getAutoLayout().moveLocomotive(other.getName(), copy.getName(), false, true));
            session.trains().placeLocomotive(to, other.getName());
            session.saveOrLog(model);
        });
    }

    /** A locomotive that stands nowhere and shares no address with the train. */
    private String notStanding()
    {
        for (Locomotive each : model.getLocomotives())
        {
            if (model.getAutoLayout().getLocomotiveLocation(each) == null && each.getAddress() != train.getAddress()
                && each.getDecoderType() != Locomotive.decoderType.MULTI_UNIT && !each.hasLinkedLocomotives()) return each.getName();
        }

        throw new AssertionError("precondition: every locomotive stands on the railway");
    }

    private Locomotive another()
    {
        for (Point point : model.getAutoLayout().getPoints())
        {
            Locomotive there = point.getCurrentLocomotive();

            if (there != null && there != train) return there;
        }

        throw new AssertionError("precondition: only one train stands on the railway");
    }

    /**
     * Everything a placement leaves: each Point's train, side, road and home, every caption, the saved files, whether
     * something is unsaved, the cut train, and the train's own name and length.
     */
    private String left() throws Exception
    {
        Components.settle();

        StringBuilder out = new StringBuilder();

        Components.run(() ->
        {
            for (Point point : model.getAutoLayout().getPoints())
            {
                if (point.getCurrentLocomotive() == null) continue;

                out.append(point.getName()).append(": ").append(point.getCurrentLocomotive().getName()).append(' ')
                    .append(point.getArrivedFrom()).append(' ').append(StandingTrains.namesOfRoad(point.getArrivedAlong()))
                    .append('\n');
            }

            out.append("homes ").append(new java.util.TreeMap<>(homes())).append('\n');

            for (TileKey at : session.stations().allStations())
            {
                out.append(called(at)).append(" = ").append(ui.stationCaptions().autonomyCaptionTextAt(at)).append('\n');
            }

            out.append("unsaved ").append(session.isDirty()).append('\n');
        });

        out.append("cut ").append(MainWindow.cutTrain(ui)).append('\n');
        out.append(train.getName()).append(' ').append(train.getTrainLength()).append('\n');
        out.append(DiskState.setup(opened.sandbox.getFolder()));

        return out.toString();
    }

    private static java.util.Map<String, String> homes()
    {
        java.util.Map<String, String> out = new java.util.HashMap<>();

        for (Point point : model.getAutoLayout().getPoints())
        {
            if (point.getHomeLoc() != null) out.put(point.getName(), point.getHomeLoc().getName());
        }

        return out;
    }

    // ---------------------------------------------------------------- a field of Save

    @DataProvider(name = "ways out")
    public Object[][] waysOut()
    {
        return new Object[][] {{"Cancel"}, {"Escape"}, {"the close box"}};
    }

    /**
     * A place picked changes nothing until Save: not the railway, a file or a caption; it lights Save and holds a run
     * back as the tab's other fields do, and is gone with the window.  The mouse wheel over the closed box picks nothing.
     *
     * MUTATION: have the box's listener press Save, or leave the pick out of `AutonomyTab.isDirty`, and this fails.
     */
    @Test(dataProvider = "ways out", timeOut = 180000)
    public void testAPickIsNothingUntilSave(String way) throws Exception
    {
        final String before = left();

        open();

        Components.run(() -> location().dispatchEvent(new MouseWheelEvent(location(), MouseWheelEvent.MOUSE_WHEEL, 0, 0, 5, 5,
            0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1)));

        assertEquals(says(), called(square), "the wheel over the closed box picked another place");
        assertFalse(SettingsWindow.saveIsLit(), "nothing is picked and Save is lit");

        final TileKey to = free(at -> true);

        answered(to);
        pick(to);

        assertTrue(SettingsWindow.saveIsLit(), "a place picked does not light Save");
        assertTrue(SettingsWindow.showing().holdsUnsavedAutonomyWork(), "a run may start over the place picked");
        assertEquals(firstDifference(before, left()), "", "the pick alone changed something");

        LocomotiveSettingsWindow.unsavedAnswerForTest = 1;

        try
        {
            LocomotiveSettingsWindow window = SettingsWindow.showing();

            if ("Cancel".equals(way)) SettingsWindow.press(SettingsWindow.cancel());
            else if ("Escape".equals(way)) Keys.press(window.getRootPane(), java.awt.event.KeyEvent.VK_ESCAPE, 0);
            else Components.run(() -> window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING)));

            assertTrue(SettingsWindow.closes(8000), way + " did not close the window");
        }
        finally
        {
            LocomotiveSettingsWindow.unsavedAnswerForTest = null;
        }

        assertEquals(firstDifference(before, left()), "", way + " kept something of the pick");
    }

    // ---------------------------------------------------------------- the same as the diagram's doors

    @DataProvider(name = "setups")
    public Object[][] setups()
    {
        return new Object[][] {{"live-snapshot"}, {"saved-by-3-1-0"}, {"saved-by-3-1-6"}};
    }

    /**
     * At every free station of three frozen setups, Save leaves byte for byte what Control+V with the same answers does:
     * the railway, homes, captions, saved files and nothing unsaved.  Then the same for taking the train off with Delete.
     *
     * MUTATION: in `DiagramTrainKeys.placeAtSave`, place with `keepHeading`, or take off with `cut`, and this fails.
     */
    @Test(dataProvider = "setups", timeOut = 540000)
    public void testSaveLeavesWhatTheDiagramsKeysLeave(String setup) throws Exception
    {
        use(setup);
        theTrain(at -> true);

        List<TileKey> to = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        int turning = 0;

        for (TileKey at : session.stations().allStations())
        {
            if (!at.equals(square) && session.trains().isEmpty(at) && ui.canTrainLandOn(name, at)) to.add(at);
        }

        assertFalse(to.isEmpty(), "precondition: " + setup + " has no free station");
        to.add(null);

        for (TileKey at : to)
        {
            if (at != null && asksBoth(at)) turning++;

            String byKeys = null;

            for (boolean keys : new boolean[] {true, false})
            {
                asFound();
                Components.run(() -> train.setTrainLength(0));
                answered(at);

                if (keys) byTheKeys(at);
                else
                {
                    open();
                    pick(at);
                    save();
                }

                String now = left();

                if (keys) byKeys = now;
                else if (!now.equals(byKeys)) wrong.add(called(at) + ": " + firstDifference(byKeys, now));
            }
        }

        if ("live-snapshot".equals(setup)) assertTrue(turning > 1, "precondition: only " + turning + " stations ask both ways");

        assertEquals(wrong.toString(), "[]", wrong.size() + " of " + to.size() + " places differ");
    }

    /** The questions of a placement there answered: the side it came in by last offered, facing the first way it can. */
    private static void answered(TileKey at)
    {
        if (at == null) return;

        List<Side> sides = session.stations().unbarredArrivalSides(at);
        Collection<Side> facings = session.stations().facingsFor(at).values();

        MainWindow.answerThePlacement(sides.isEmpty() ? null : sides.get(sides.size() - 1).name(),
            facings.isEmpty() ? null : facings.iterator().next(), null);
    }

    /** Control+V of this train there, or Delete over it. */
    private void byTheKeys(TileKey at) throws Exception
    {
        if (at == null)
        {
            assertEquals(MainWindow.keyOver(ui, square, DELETE, false), Boolean.TRUE);

            return;
        }

        if (ui.getActiveLoc() != train) Components.run(() -> ui.mapLocToCurrentButton(name));

        assertTrue(Components.waitFor(() -> ui.getActiveLoc() == train, 10000), "precondition: " + name + " is not active");
        assertEquals(MainWindow.keyOver(ui, at, CONTROL_V, true), Boolean.TRUE);
        assertEquals(session.trains().squareOfTrain(name), at, "precondition: Control+V placed nothing on " + called(at));
    }

    private static String firstDifference(String a, String b)
    {
        if (a.equals(b)) return "";

        int at = 0;

        while (at < Math.min(a.length(), b.length()) && a.charAt(at) == b.charAt(at)) at++;

        return "<" + a.substring(Math.max(0, at - 60), Math.min(a.length(), at + 60)) + "> became <"
            + b.substring(Math.max(0, at - 60), Math.min(b.length(), at + 60)) + ">";
    }

    /**
     * A length typed in the same Save counts for the question how far back the tail lies: that is asked once, over this
     * window, and its answer leaves what the length saved first and then Control+V with that answer leave.
     *
     * MUTATION: ask with the train's own length in `DiagramTrainKeys.place`, or leave the answer out of `recordTheTail`,
     * and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheTypedLengthCountsForTheTail() throws Exception
    {
        final TileKey tunnel = StandingTrain.squareNamed(session, "Tunnel");
        final String crossed = crossed();
        String byKeys = null;

        for (boolean keys : new boolean[] {true, false})
        {
            asFound();
            Components.run(() -> train.setTrainLength(0));
            MainWindow.answerThePlacement("N", Side.S, keys ? crossed : null);

            open();
            typeLength(5);

            if (!keys) pick(tunnel);

            final LocomotiveSettingsWindow window = SettingsWindow.showing();

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                answering.looking(dialog ->
                {
                    javax.swing.JList<?> list = Components.all(dialog, javax.swing.JList.class, l -> true).get(0);

                    list.setSelectedIndex(list.getModel().getSize() - 1);
                });
                save();

                assertEquals(answering.questions().size(), keys ? 0 : 1, "asked: " + answering.asked());
                if (!keys) assertEquals(answering.questions().get(0).owner, window, "the list is not over this window");
            }

            if (keys) byTheKeys(tunnel);

            String now = left();

            assertTrue(now.contains("Tunnel") && standing().getArrivedAlong() != null, "precondition: no road was recorded");

            if (keys) byKeys = now;
            else assertEquals(firstDifference(byKeys, now), "");
        }
    }

    private Point standing()
    {
        return model.getAutoLayout().getLocomotiveLocation(train);
    }

    /** The farthest sensor a train of five units at Tunnel can have crossed, coming from the north. */
    private static String crossed()
    {
        List<TailCrossedPrompt.Choice> choices = TailCrossedPrompt.choicesFor(model.getAutoLayout(),
            model.getAutoLayout().getPoint("Tunnel (southbound)"), "N", 5, null);

        assertTrue(choices.size() > 1, "precondition: nothing to ask of a train of five units at Tunnel");

        return choices.get(choices.size() - 1).getFarthest().getName();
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
        final Locomotive other = another();
        final TileKey others = session.trains().squareOfTrain(other.getName());
        final TileKey to = free(at -> true);

        open();

        assertEquals(listed(), expected(), "the list as opened");
        assertFalse(listed().contains(called(others)), "the list offers the station " + other.getName() + " stands at");

        moveElsewhere(other, to);
        SettingsWindow.tick();

        assertEquals(listed(), expected(), "the list after " + other.getName() + " moved");
        assertTrue(listed().contains(called(others)) && !listed().contains(called(to)), "the list did not follow");

        // In the setup alone, as a train the railway has no place for
        Components.run(() -> model.getAutoLayout().getLocomotiveLocation(other).setLocomotive(null));
        SettingsWindow.tick();

        assertFalse(listed().contains(called(to)), "the list offers a station the setup has a train at");

        // Renamed since the railway was built, which holds no place of that name
        final TileKey stale = free(at -> true);

        Components.run(() -> session.stations().setPointName(stale, "Renamed"));
        SettingsWindow.tick();

        assertFalse(listed().contains(called(stale)), "the list offers a station the railway has no place for");
    }

    private List<String> expected()
    {
        List<String> out = new ArrayList<>();

        for (TileKey at : session.stations().allStations())
        {
            boolean taken = false;

            for (Point copy : ui.stationCaptions().getAutonomyOccupantsForTile(at)) taken |= copy.getCurrentLocomotive() != train;

            if (at.equals(square) || !taken && ui.canTrainLandOn(name, at)) out.add(called(at));
        }

        out.sort(String.CASE_INSENSITIVE_ORDER);
        out.add(0, off());

        return out;
    }

    /**
     * Two stations of one name on two pages carry their page, the pick stays with its square, and Save goes to that one.
     *
     * MUTATION: leave the page out of `AutonomyTab.nameOf`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTwoStationsOfOneNameAreToldApart() throws Exception
    {
        final TileKey one = free(testTheLocationInLocomotiveSettings::ordinary);
        final TileKey two = free(at -> ordinary(at) && !at.getPage().equals(one.getPage()));

        Components.run(() ->
        {
            session.stations().setPointName(two, called(one));
            ui.rebuildRunningLayoutFromSetup();
        });
        Components.settle();

        open();

        final String second = I18n.f("autosetup.ui.whyStationOnPage", called(two), two.getPage());

        assertTrue(listed().contains(I18n.f("autosetup.ui.whyStationOnPage", called(one), one.getPage())), "" + listed());
        assertFalse(listed().contains(called(one)), "a name two stations have stands alone in the list");

        pick(second);
        SettingsWindow.tick();
        assertEquals(says(), second);
        save();

        assertEquals(session.trains().squareOfTrain(name), two, "the train went to the other station of that name");
    }

    // ---------------------------------------------------------------- refused at Save

    @DataProvider(name = "meanwhile")
    public Object[][] meanwhile()
    {
        return new Object[][] {{"another train"}, {"another train during the question"}, {"a page edit"},
            {"a route during the question"}, {"an editor"}, {"an editor, taking it off"}, {"a taken name"},
            {"a multi-unit with members"}};
    }

    /**
     * What came after the pick is asked again at Save, and once more after its questions: Save says why, changes nothing,
     * and the window keeps the place and the length typed with it.
     *
     * MUTATION: leave `stillMay` out of either place in `DiagramTrainKeys`, or any question out of `AutonomyTab.mayGo`, or
     * write the name before the move in `LocomotiveActions.writeNameAndAddress`, and its row fails.
     */
    @Test(dataProvider = "meanwhile", timeOut = 180000)
    public void testWhatCameMeanwhileIsRefused(String what) throws Exception
    {
        final Locomotive other = another();
        final boolean late = what.endsWith("during the question");
        final boolean route = what.startsWith("a route");
        final boolean editor = what.startsWith("an editor");
        final TileKey to = "an editor, taking it off".equals(what) ? null : free(late || "another train".equals(what)
            ? testTheLocationInLocomotiveSettings::asksBoth : testTheLocationInLocomotiveSettings::ordinary);
        final TileKey others = session.trains().squareOfTrain(other.getName());
        final Object editorWas = MainWindow.openEditor(ui);
        final boolean members = "a multi-unit with members".equals(what);
        final String said = (members ? I18n.t("loc.changeToMultiUnitNotAllowed") : route ? I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)
            : editor ? I18n.t("autosetup.ui.menuEditorOpen")
            : "a taken name".equals(what) ? I18n.f("loc.ui.errorLocomotiveAlreadyExists", other.getName())
            : I18n.f("loc.ui.errorLocationNotFree", called(to))).replaceAll("\\s+", " ");

        if (members) assertEquals(((MarklinLocomotive) train).setLinkedLocomotives(Collections.singletonMap(notStanding(), 1.0)),
            1, "precondition: no member was linked");

        open();
        pick(to);
        typeLength(length + 3);

        if (members) Components.select(SettingsWindow.part("settings.decoder", JComboBox.class), Locomotive.decoderType.MULTI_UNIT);
        if (members) SettingsWindow.type("settings.address", "77");

        if ("a taken name".equals(what)) SettingsWindow.type("settings.name", other.getName());
        else SettingsWindow.type("settings.name", name + " x");

        if ("another train".equals(what)) moveElsewhere(other, to);
        if ("a page edit".equals(what)) Components.run(() ->
        {
            session.getStore().setStation(to, false);
            session.saveOrLog(model);
        });

        final String before = left();
        final boolean[] came = {false};

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            if (late) answering.looking(dialog ->
            {
                if (!came[0] && route) RunningRoute.aRouteRuns(ui, true);
                if (!came[0] && !route) moveElsewhere(other, to);

                came[0] = true;
            });
            if (editor) MainWindow.setEditorOnItsWay(ui, true);

            SettingsWindow.press(SettingsWindow.save());

            assertTrue(Components.waitFor(() -> lastOf(answering.asked()).equals(said), 8000), "not said: " + said + " but "
                + answering.asked());
            Components.settle();
            assertEquals(answering.questions().size(), late ? 3 : 1, "asked: " + answering.asked());

            for (Answering.Question question : answering.questions())
            {
                assertEquals(question.owner, SettingsWindow.showing(), question.message + " is not over this window");
            }
        }
        finally
        {
            if (route) RunningRoute.aRouteRuns(ui, false);
            if (editor) MainWindow.setEditorOnItsWay(ui, false);
            if (members) ((MarklinLocomotive) train).setLinkedLocomotives(Collections.<String, Double>emptyMap());

            MainWindow.set(ui, "openEditor", editorWas);
        }

        if (!late || route) assertEquals(firstDifference(before, left()), "", "Save changed something");

        assertEquals(session.trains().squareOfTrain(name), square, "the train was moved");
        assertEquals(session.trains().squareOfTrain(other.getName()), what.startsWith("another train") ? to : others,
            other.getName() + " was put off");
        assertEquals(train.getName(), name, "the new name was saved");
        assertEquals(train.getTrainLength() == null ? 0 : train.getTrainLength(), length, "the length was saved");
        assertNotNull(SettingsWindow.showing(), "the window closed");
        assertEquals(says(), called(to), "the pick is gone");
        assertEquals(Components.onTheEventThread(() -> SettingsWindow.part("autonomy.length", JSpinner.class).getValue()),
            (Object) (length + 3), "the length typed is gone");
    }

    private static String lastOf(List<String> asked)
    {
        return asked.isEmpty() ? "" : asked.get(asked.size() - 1).replaceAll("\\s+", " ");
    }

    // ---------------------------------------------------------------- the questions

    @DataProvider(name = "questions")
    public Object[][] questions()
    {
        return new Object[][] {{"the side"}, {"the facing"}, {"the tail"}};
    }

    /**
     * Each question of a placement comes over this window; closing one leaves everything as it was, the length and the
     * name of the same Save included, and the window open with what was typed.
     *
     * MUTATION: leave `wasDismissed` out of `DiagramTrainKeys.place`, or `pressFromWindow` out of `AutonomyTab.move`, and
     * this fails.
     */
    @Test(dataProvider = "questions", timeOut = 180000)
    public void testAQuestionClosedLeavesAllAsItWas(String which) throws Exception
    {
        final TileKey to = "the tail".equals(which) ? StandingTrain.squareNamed(session, "Tunnel")
            : free(testTheLocationInLocomotiveSettings::asksBoth);
        final int number = "the side".equals(which) ? 1 : "the facing".equals(which) ? 2 : asksBoth(to) ? 3 : 1;
        Components.run(() -> train.setTrainLength(0));

        final String before = left();
        final int[] count = {0};

        open();
        pick(to);
        typeLength(5);
        SettingsWindow.type("settings.name", name + " x");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            answering.looking(dialog ->
            {
                if (++count[0] == number) dialog.dispose();
            });
            SettingsWindow.press(SettingsWindow.save());

            assertTrue(answering.awaitAsked(number, 8000), "only " + answering.asked());
            Components.settle();
            assertEquals(answering.questions().size(), number, "another question came after: " + answering.asked());

            for (Answering.Question question : answering.questions())
            {
                assertEquals(question.owner, SettingsWindow.showing(), question.message + " is not over this window");
            }
        }

        assertEquals(firstDifference(before, left()), "", "the closed question left something changed");
        assertEquals(says(), called(to), "the pick is gone");
        assertTrue(SettingsWindow.saveIsLit(), "Save is gray with the pick still waiting");
    }

    // ---------------------------------------------------------------- the box gray, and Change Direction

    @DataProvider(name = "reasons")
    public Object[][] reasons()
    {
        return new Object[][]
        {
            {"a route", ControlHints.NO_EDITS_WHILE_RUNNING},
            {"an editor", "autosetup.ui.menuEditorOpen"},
            {"no railway", "layout.ui.hintNoAutonomyToEdit"},
            {"no setup", "layout.ui.hintNoAutonomyToEdit"},
        };
    }

    /**
     * The box is gray with its reason while a run or a route holds the setup, an editor is open or on its way, or no
     * configuration is loaded, and is live again after.
     *
     * A place picked and not saved waits, but not where nothing is loaded: Save could only refuse it.
     *
     * MUTATION: leave this case's question out of `AutonomyTab.followLocation`, and its row fails; keep the pick with
     * nothing loaded, and the two last rows do.
     */
    @Test(dataProvider = "reasons", timeOut = 180000)
    public void testTheBoxIsGrayWithItsReason(String state, String reason) throws Exception
    {
        open();
        assertTrue(Components.onTheEventThread(location()::isEnabled), "precondition: gray from the start");
        assertNull(Components.onTheEventThread(location()::getToolTipText), "a whole name needs no tooltip");

        final TileKey to = free(testTheLocationInLocomotiveSettings::ordinary);
        pick(to);

        try
        {
            if ("a route".equals(state)) RunningRoute.aRouteRuns(ui, true);
            if ("an editor".equals(state)) MainWindow.setEditorOnItsWay(ui, true);
            if ("no railway".equals(state)) Components.run(() -> model.clearAutoLayout());
            if ("no setup".equals(state)) Components.run(() -> MainWindow.setSession(ui, null));

            SettingsWindow.tick();

            assertFalse(Components.onTheEventThread(location()::isEnabled), "the box is live with " + state);
            assertEquals(says().equals(called(to)), !state.startsWith("no "), "the pick with " + state);
            assertEquals(plain(Components.onTheEventThread(location()::getToolTipText)), I18n.t(reason));
        }
        finally
        {
            if ("a route".equals(state)) RunningRoute.aRouteRuns(ui, false);
            if ("an editor".equals(state)) MainWindow.setEditorOnItsWay(ui, false);
            if ("no railway".equals(state)) StandingTrain.reloadWithoutFolding(ui, session.getStore().getActiveConfiguration());
            if ("no setup".equals(state)) Components.run(() -> MainWindow.setSession(ui, session));
        }

        Components.settle();
        SettingsWindow.tick();
        assertTrue(Components.onTheEventThread(location()::isEnabled), "the box stays gray after " + state);
    }

    private static String plain(String tooltip)
    {
        return String.valueOf(tooltip).replaceAll("<br>", " ").replaceAll("<[^>]+>", "").replaceAll("\\s+", " ");
    }

    /**
     * While a place is picked and not saved, Change Direction is gray and says to save first; picking the train's own
     * station again gives it back.  Location follows a move made elsewhere, but not over a waiting pick, until the train
     * stands there by itself.
     *
     * MUTATION: leave the pick out of `AutonomyTab.followFacing`, or show `here` over `picked` in `fillLocation`, and this
     * fails.
     */
    @Test(timeOut = 180000)
    public void testAWaitingPickHoldsChangeDirectionAndItsPlace() throws Exception
    {
        final TileKey first = free(testTheLocationInLocomotiveSettings::ordinary);
        final TileKey second = free(testTheLocationInLocomotiveSettings::ordinary, first);
        final JButton turn;

        open();
        turn = SettingsWindow.part("autonomy.turn", JButton.class);
        assertTrue(Components.onTheEventThread(turn::isEnabled), "precondition: Change Direction is gray");

        pick(first);
        assertFalse(Components.onTheEventThread(turn::isEnabled), "Change Direction is live with a place waiting");
        assertEquals(plain(Components.onTheEventThread(turn::getToolTipText)), I18n.t("loc.ui.settingsSaveLocationFirst"));

        pick(square);
        assertTrue(Components.onTheEventThread(turn::isEnabled), "Change Direction stays gray with nothing waiting");
        assertFalse(SettingsWindow.saveIsLit(), "the train's own station picked again lights Save");

        moveElsewhere(train, second);
        SettingsWindow.tick();
        assertEquals(says(), called(second), "Location did not follow the train");

        pick(first);
        moveElsewhere(train, square);
        SettingsWindow.tick();
        assertEquals(says(), called(first), "a move elsewhere took the place of the pick");

        moveElsewhere(train, first);
        SettingsWindow.tick();
        assertEquals(says(), called(first));
        assertFalse(SettingsWindow.saveIsLit(), "the train stands at the place picked and Save is still lit");
    }

    // ---------------------------------------------------------------- the cut train

    /**
     * A train cut with Control+X and placed here is let go of, facing the way Control+V would have put it down; one cut
     * before it, when another is placed, stays cut.
     *
     * MUTATION: leave `forgetCut` out of `DiagramTrainKeys.place`, or let go of any cut train there, and this fails.
     */
    @Test(timeOut = 180000)
    public void testACutTrainPlacedHereIsLetGoOf() throws Exception
    {
        final TileKey to = free(testTheLocationInLocomotiveSettings::ordinary);
        final Locomotive other = another();
        String byKeys = null;

        for (boolean keys : new boolean[] {true, false})
        {
            asFound();
            assertEquals(MainWindow.keyOver(ui, square, CONTROL_X, true), Boolean.TRUE);
            assertEquals(MainWindow.cutTrain(ui), train, "precondition: Control+X cut nothing");

            if (keys) assertEquals(MainWindow.keyOver(ui, to, CONTROL_V, true), Boolean.TRUE);
            else
            {
                open();
                assertEquals(says(), off(), "a cut train still stands somewhere");
                pick(to);
                save();
            }

            assertEquals(session.trains().squareOfTrain(name), to);
            assertNull(MainWindow.cutTrain(ui), "the train placed is still held for Control+V");

            if (keys) byKeys = left();
            else assertEquals(firstDifference(byKeys, left()), "");
        }

        asFound();
        assertEquals(MainWindow.keyOver(ui, session.trains().squareOfTrain(other.getName()), CONTROL_X, true), Boolean.TRUE);
        open();
        pick(to);
        save();
        assertEquals(MainWindow.cutTrain(ui), other, "placing " + name + " let go of " + other.getName());
    }

    /**
     * A new name, a length and a place in one Save all go through, and the setup has the train by its new name there.
     *
     * MUTATION: leave `autonomyTab::move` out of `LocomotiveSettingsWindow.write` where the name changes, and this fails.
     */
    @Test(timeOut = 180000)
    public void testANameAndAPlaceGoTogether() throws Exception
    {
        final TileKey to = free(testTheLocationInLocomotiveSettings::ordinary);

        open();
        pick(to);
        typeLength(length + 1);
        SettingsWindow.type("settings.name", name + " x");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            save();
        }

        assertEquals(train.getName(), name + " x");
        assertEquals(session.trains().squareOfTrain(name + " x"), to);
        assertEquals(session.trains().getLocomotiveNameAt(to), name + " x");
        assertEquals((int) train.getTrainLength(), length + 1);
        assertFalse(session.isDirty(), "something is left unsaved");
    }
}
