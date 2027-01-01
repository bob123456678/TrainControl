package ui;

import java.awt.Component;
import java.awt.Container;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Handler;
import java.util.logging.Logger;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Components;
import support.DiskState;
import support.LanguageFit;
import support.LogTap;
import support.MainWindow;
import support.Mouse;
import support.Railway;
import support.RunningRoute;
import support.SettingsWindow;
import support.StandingTrain;
import support.StationDoors;
import support.Teardown;
import support.WireRecorder;

/**
 * The rows Facing and Location on the Autonomy tab of Locomotive Settings (FR-366): which way the train faces on the
 * railway, Change Direction, which turns it at once as the station menu's does, and the station it stands at.  On the
 * frozen copy of Adam's railway, with a train standing where the track allows two facings.
 */
public class testTheFacingInLocomotiveSettings
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;

    private JSONObject asFound;
    private String train;
    private TileKey square;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Railway opened = Railway.open("live-snapshot");

        sandbox = opened.sandbox;
        model = opened.model;
        ui = opened.ui;

        Components.settle();

        session = ui.getAutonomySession();

        final String active = session.getStore().getActiveConfiguration();

        if (ui.getActiveDiagramConfiguration() == null) Components.run(() -> ui.getAutonomyViewerPanel().load(active, false));

        Components.settle();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        Teardown.close(sandbox, model, ui);
    }

    @BeforeMethod
    public void aTrainThatCanTurn()
    {
        asFound = session.edits().snapshotSetup();
        rebuild();

        train = null;

        for (Point point : model.getAutoLayout().getPoints())
        {
            TileKey at = point.getCurrentLocomotive() == null ? null : session.getStationIndex().squareOf(point);

            if (train == null && at != null && session.trains().facingChoices(at).size() == 2)
            {
                train = point.getCurrentLocomotive().getName();
                square = at;
            }
        }

        assertNotNull(train, "precondition: no train of the snapshot stands where the track allows two facings");
    }

    @AfterMethod(alwaysRun = true)
    public void putBack()
    {
        Mouse.closeMenus();
        SettingsWindow.closeIfOpen();
        session.edits().restoreSetup(asFound);
        rebuild();
    }

    private static void rebuild()
    {
        Components.run(() -> ui.rebuildRunningLayoutFromSetup());
        settle();
    }

    /** Lets the program's own follow-up of a turn run; a rebuild asked for here would do it for the program. */
    private static void settle()
    {
        Components.settle();
        Components.settle();
    }

    /** Opens the tab, its once-a-second look stopped so that a claim says when the window looks. */
    private static void open(String train) throws Exception
    {
        assertTrue(SettingsWindow.open(ui, model.getLocByName(train), LocomotiveSettingsWindow.Tab.AUTONOMY, null));
        assertNotNull(SettingsWindow.awaited(), "the window is not on screen");
        SettingsWindow.stopTheWatch();
    }

    private static JButton button()
    {
        return SettingsWindow.part("autonomy.turn", JButton.class);
    }

    private static JComboBox<?> location()
    {
        return SettingsWindow.part("autonomy.location", JComboBox.class);
    }

    /** How wide the location's words are drawn, and how much room they have beside the arrow; event thread only. */
    private static int[] wantedAndHad()
    {
        JLabel words = new JLabel(location().getSelectedItem().toString());

        words.setFont(location().getFont());

        return new int[] {words.getPreferredSize().width, location().getWidth() - location().getComponent(0).getWidth()};
    }

    /** What the two rows say: the facing, nothing where the row holds the button alone, then the location. */
    private static String says()
    {
        final JLabel facing = SettingsWindow.part("autonomy.facing", JLabel.class);

        return Components.onTheEventThread(() -> (facing.isVisible() ? facing.getText() : "") + " at " + location().getSelectedItem());
    }

    /** What they say of a train facing this way, null where that is not known, on a square. */
    private static String facing(Side side, TileKey at)
    {
        return I18n.t(side == null ? "autosetup.ui.tailCrossedNotKnown" : "autosetup.ui.facingWord" + side.name()) + " at "
            + session.stations().describeTile(at);
    }

    /** What they say of a train that stands nowhere. */
    private static String nowhere()
    {
        return " at " + I18n.t("loc.ui.settingsNotOnDiagram");
    }

    private static Side onTheRailway(TileKey at)
    {
        return session.trains().facingOnTheRailway(at, model.getAutoLayout());
    }

    private Side theOther(Side side)
    {
        return session.trains().theOtherFacing(square, side);
    }

    /** What a turn leaves for the user to see and for the next start: railway, setup, its file and the caption. */
    private String left() throws Exception
    {
        File file = new File(ui.localLayoutPath(), "config/autonomy/configuration-"
            + session.getStore().getActiveConfiguration() + ".json");

        return onTheRailway(square) + " " + session.trains().getFacing(square) + " saved " + !session.isDirty() + " "
            + session.trains().trainStanding(square) + " "
            + Components.onTheEventThread(() -> ui.stationCaptions().autonomyCaptionTextAt(square)) + " "
            + DiskState.json(file).toString().hashCode();
    }

    /**
     * Change Direction turns the train at once, on the railway and in the setup, and leaves what the station menu's
     * Change Direction leaves: the caption, the saved file and nothing unsaved.
     *
     * MUTATION: in `AutonomyEditorPanel.faceTrain`, leave out `chooseFacing`, or run it bare with neither `gesture` nor
     * `placementChanged`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheButtonTurnsTheTrainAsTheStationMenuDoes() throws Exception
    {
        final Side was = onTheRailway(square);
        final Side other = theOther(was);
        String byTheMenu = null;

        for (Side now : new Side[] {was, other})
        {
            JMenuItem change = (JMenuItem) Components.withText(StationDoors.diagramMenu(ui, square),
                I18n.f("autosetup.ui.menuChangeDirection", AutonomyEditorPanel.menuSide(now.name())));

            Mouse.choose(change);
            Mouse.closeMenus();
            settle();

            if (now == was) byTheMenu = left();
        }

        String before = left();

        assertNotEquals(before, byTheMenu, "precondition: a turn leaves nothing to see");

        open(train);
        assertEquals(says(), facing(was, square), "the row does not say how the train stands");

        SettingsWindow.press(button());

        assertEquals(onTheRailway(square), other, "the train was not turned on the railway");
        assertEquals(session.trains().getFacing(square), other, "the train was not turned in the setup");
        assertEquals(says(), facing(other, square), "the row still says the old facing");

        settle();

        assertEquals(left(), byTheMenu, "the button leaves something else than the station menu does");
    }

    /**
     * The turn is no part of Save: Save stays gray, a typed length thrown away at Cancel leaves the train turned, and a
     * run may start over it.
     *
     * MUTATION: count the facing in `AutonomyTab.isDirty`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheTurnIsNoPartOfSave() throws Exception
    {
        final Side other = theOther(onTheRailway(square));

        open(train);
        SettingsWindow.press(button());

        assertFalse(SettingsWindow.saveIsLit(), "the turn lit Save");
        assertFalse(SettingsWindow.showing().holdsUnsavedAutonomyWork(), "the turn waits to be saved");

        Components.run(() -> SettingsWindow.part("autonomy.length", JSpinner.class).setValue(77));

        assertTrue(SettingsWindow.saveIsLit(), "precondition: a typed length does not light Save");

        SettingsWindow.cancelDiscarding();

        assertTrue(SettingsWindow.closes(8000), "Cancel did not close the window");
        assertEquals(onTheRailway(square), other, "Cancel turned the train back");
        assertEquals(session.trains().getFacing(square), other, "Cancel turned the train back in the setup");
    }

    /**
     * Nothing is sent to the locomotive, whose own direction stays.
     *
     * MUTATION: have `AutonomyTab.face` switch the locomotive's direction too, and this fails.
     */
    @Test(timeOut = 180000)
    public void testNothingIsSentToTheLocomotive() throws Exception
    {
        final boolean forward = model.getLocByName(train).goingForward();

        open(train);

        final WireRecorder wire = WireRecorder.open();

        try
        {
            int mark = wire.mark();
            Side was = onTheRailway(square);

            SettingsWindow.press(button());

            assertNotEquals(onTheRailway(square), was, "precondition: the train was not turned");
            assertEquals(wire.sentSince(mark).toString(), "[]", "a turn on the diagram sent something");
        }
        finally
        {
            wire.close();
        }

        assertEquals(model.getLocByName(train).goingForward(), forward, "the locomotive's own direction changed");
    }

    @DataProvider(name = "reasons")
    public Object[][] reasons()
    {
        return new Object[][]
        {
            {"nowhere", "autolayout.why.notOnGraph"},
            {"one facing", "autosetup.ui.hintFacingOnlyOne"},
            {"a run", ControlHints.NO_EDITS_WHILE_RUNNING},
            {"an editor", "autosetup.ui.menuEditorOpen"},
        };
    }

    /**
     * Change Direction is gray with its reason: the train stands nowhere, the track allows it one facing, a run holds
     * the setup, or an editor does.  The row still says how a standing train faces, and is live again afterward.
     *
     * MUTATION: leave this case's question out of `AutonomyTab.followFacing`, and its row fails.
     */
    @Test(dataProvider = "reasons", timeOut = 180000)
    public void testItIsGrayWithItsReason(String state, String reason) throws Exception
    {
        String shown = train;
        TileKey at = square;

        if ("nowhere".equals(state)) shown = StandingTrain.standingNowhere(model, session);
        else if ("one facing".equals(state))
        {
            at = squareWithOneFacing();
            StandingTrain.standOn(model, session, train, at);
        }

        open(shown);

        final Object editorWas = MainWindow.openEditor(ui);

        try
        {
            if ("a run".equals(state)) RunningRoute.aRouteRuns(ui, true);
            if ("an editor".equals(state)) Components.run(() -> ui.openAutonomyEditor(square, (java.util.List<TileKey>) null));

            Components.settle();
            SettingsWindow.tick();

            assertFalse(Components.onTheEventThread(button()::isEnabled), "Change Direction is live with " + state);
            assertTrue(plain(Components.onTheEventThread(button()::getToolTipText)).contains(I18n.t(reason)),
                "with " + state + " it says: " + button().getToolTipText());
            assertEquals(says(), "nowhere".equals(state) ? nowhere()
                : facing(session.trains().facingFacts(at).current(), at));
        }
        finally
        {
            if ("a run".equals(state)) RunningRoute.aRouteRuns(ui, false);
            if ("an editor".equals(state)) support.EditorWindow.closeAll();
            MainWindow.set(ui, "openEditor", editorWas);
        }

        Components.settle();
        SettingsWindow.tick();

        assertEquals(Components.onTheEventThread(button()::isEnabled), Boolean.valueOf(at == square && shown.equals(train)),
            "after " + state);
    }

    /** A tooltip's words, without the breaks that wrap it. */
    private static String plain(String tooltip)
    {
        return tooltip.replaceAll("<br>", " ").replaceAll("<[^>]+>", "").replaceAll("\\s+", " ");
    }

    /** Takes the train off the railway, then changes the setup, which alone answers for it from here. */
    private void onTheSetupAlone(Runnable change)
    {
        Components.run(() ->
        {
            for (Point point : model.getAutoLayout().getPoints())
            {
                if (point.isOccupied() && train.equals(point.getCurrentLocomotive().getName())) point.setLocomotive(null);
            }

            change.run();
        });
    }

    private static TileKey squareWithOneFacing()
    {
        for (TileKey at : session.getStore().getNamedTiles())
        {
            if (session.getStore().isStation(at) && model.getLayout(at.getPage()) != null
                && session.trains().facingChoices(at).size() == 1) return at;
        }

        throw new AssertionError("precondition: no station of the snapshot allows one facing");
    }

    /**
     * The row follows the railway while the window is open: a turn made elsewhere, and the train taken off.  A press on
     * a row drawn before that turn only draws it again, so it never turns the train back.
     *
     * MUTATION: leave `followFacing` out of `refresh`, or the comparison with the shown facing out of `AutonomyTab.turn`,
     * and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheRowFollowsTheRailway() throws Exception
    {
        final Side was = onTheRailway(square);
        final Side other = theOther(was);

        open(train);
        Components.run(() -> session.setFacingAndMove(square, other));

        assertEquals(says(), facing(was, square), "precondition: the window looked by itself");

        SettingsWindow.press(button());

        assertEquals(onTheRailway(square), other, "a press on an old row turned the train back");

        Components.run(() -> session.setFacingAndMove(square, was));
        SettingsWindow.tick();

        assertEquals(says(), facing(was, square), "the row did not follow the turn");

        onTheSetupAlone(() -> session.trains().placeLocomotive(square, null));
        SettingsWindow.tick();

        assertEquals(says(), nowhere(), "the row did not follow the train off the railway");
    }

    /**
     * The row asks the setup there is now: gone under the open window and back, it says so, then the facing again.
     *
     * MUTATION: in `AutonomyTab.followFacing`, ask the setup the tab was made with, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheRowAsksTheSetupThereIsNow() throws Exception
    {
        final String stands = facing(onTheRailway(square), square);

        open(train);

        try
        {
            Components.run(() -> MainWindow.setSession(ui, null));
            SettingsWindow.tick();
            assertEquals(says(), nowhere(), "without a setup");
        }
        finally
        {
            Components.run(() -> MainWindow.setSession(ui, session));
        }

        SettingsWindow.tick();
        assertEquals(says(), stands, "with the setup back");
    }

    /**
     * A train under way holds every Point of its path; the row says how it faces where it is, not at the first of them.
     *
     * MUTATION: in `SetupTrains.squareOfTrain`, answer with the square of `holding.get(0)`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testUnderWayItSaysWhereTheTrainIs() throws Exception
    {
        final Object[] sent = StandingTrain.dispatchATrain(ui, null);

        try
        {
            final TileKey from = session.stations().tileForPointName((String) sent[1]);

            open((String) sent[0]);

            assertEquals(says(), facing(session.stations().facingsFor(from).get((String) sent[1]), from),
                "the train set off from " + sent[1] + " to " + sent[2]);
            assertFalse(Components.onTheEventThread(button()::isEnabled), "a train under way can be turned");
        }
        finally
        {
            ((Thread) sent[3]).interrupt();
            ((Thread) sent[3]).join(20000);
        }
    }

    /**
     * Where the train's facing is not known, there is no one other to turn it to, and the button lists the ways it can
     * face, as the station menu does.
     *
     * MUTATION: leave the list out of `AutonomyTab.turn`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testWithNoFacingKnownTheButtonLists() throws Exception
    {
        final List<Side> ways = session.trains().facingChoices(square);

        // In the setup alone, as before its railway is loaded
        onTheSetupAlone(() -> session.trains().setFacing(square, null));
        open(train);

        assertEquals(says(), facing(null, square));

        SettingsWindow.press(button());

        JPopupMenu list = list();

        assertEquals(list.getComponentCount(), ways.size(), "the list is not the ways the train can face");

        Mouse.choose((JMenuItem) Components.withText(list, I18n.t("autosetup.ui.facing" + ways.get(1).name())));
        Components.settle();

        assertEquals(session.trains().getFacing(square), ways.get(1), "the way chosen was not recorded");
    }

    /** The list the button opened. */
    private static JPopupMenu list()
    {
        JPopupMenu list = Components.onTheEventThread(() ->
        {
            for (javax.swing.MenuElement at : javax.swing.MenuSelectionManager.defaultManager().getSelectedPath())
            {
                if (at instanceof JPopupMenu) return (JPopupMenu) at;
            }

            return null;
        });

        assertNotNull(list, "the button opened no list");

        return list;
    }

    @DataProvider(name = "meanwhile")
    public Object[][] meanwhile()
    {
        return new Object[][] {{"a run began"}, {"the train was taken off"}};
    }

    /**
     * A way chosen from a list left open turns nothing once a run holds the setup, which is said, or once the train is
     * no longer where the list was opened for it.
     *
     * MUTATION: leave `refusedWhileRunning` out of `AutonomyEditorPanel.faceTrain`, or the square's comparison out of
     * the list's items in `AutonomyTab.turn`, and its row fails.
     */
    @Test(dataProvider = "meanwhile", timeOut = 180000)
    public void testAListLeftOpenTurnsNothing(String meanwhile) throws Exception
    {
        final boolean run = "a run began".equals(meanwhile);

        onTheSetupAlone(() -> session.trains().setFacing(square, null));
        open(train);
        SettingsWindow.press(button());

        final JMenuItem way = (JMenuItem) list().getComponent(1);

        try
        {
            if (run) RunningRoute.aRouteRuns(ui, true);
            else Components.run(() -> session.trains().placeLocomotive(square, null));

            SettingsWindow.tick();

            if (run)
            {
                assertEquals(SettingsWindow.asked(() -> Mouse.choose(way)).toString().replaceAll("\\s+", " "),
                    "[" + I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING) + "]");
            }
            else Mouse.choose(way);

            Components.settle();

            assertNull(session.trains().getFacing(square), "the train was turned after " + meanwhile);
        }
        finally
        {
            if (run) RunningRoute.aRouteRuns(ui, false);
        }
    }

    /**
     * The row names the station the railway has the train at, not the one the setup still has it at.  A press on the row
     * drawn before the train came there only draws it again.
     *
     * MUTATION: leave the railway out of `SetupTrains.squareOfTrain`, or the square's comparison out of
     * `AutonomyTab.turn`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAPressAfterTheTrainMovedOnlyDrawsTheRow() throws Exception
    {
        final Side was = onTheRailway(square);
        TileKey to = null;
        String copy = null;

        for (TileKey at : session.getStore().getNamedTiles())
        {
            if (to != null || at.equals(square) || !session.getStore().isStation(at)
                || session.trains().trainStanding(at) != null || session.trains().facingChoices(at).size() != 2) continue;

            for (Map.Entry<String, Side> each : session.stations().facingsFor(at).entrySet())
            {
                if (each.getValue() != was || model.getAutoLayout().getPoint(each.getKey()) == null) continue;

                to = at;
                copy = each.getKey();
            }
        }

        assertNotNull(to, "precondition: no other free station lets a train face " + was + " and turn");

        final TileKey now = to;
        final String point = copy;

        open(train);
        Components.run(() -> assertTrue(model.getAutoLayout().moveLocomotive(train, point, true)));

        assertEquals(says(), facing(was, square), "precondition: the window looked by itself");
        assertEquals(session.trains().getLocomotiveNameAt(square), train, "precondition: the setup followed the railway");

        SettingsWindow.press(button());

        assertEquals(onTheRailway(now), was, "a press on an old row turned the train at its new station");
        assertEquals(says(), facing(was, now), "the row does not name the station the railway has the train at");
    }

    /**
     * While the setup cannot be read, the open window's looks read it no more: the log stays as still as without it.
     *
     * MUTATION: ask `getAutonomySession()`, which reads the setup when there is none, in `AutonomyTab.followFacing`, and
     * this fails.
     */
    @Test(timeOut = 180000)
    public void testADamagedSetupIsNotReadAtEveryLook() throws Exception
    {
        final File setup = new File(ui.localLayoutPath(), "config/autonomy/setup.json");
        final byte[] whole = Files.readAllBytes(setup.toPath());
        final List<String> logged = Collections.synchronizedList(new ArrayList<>());
        final Logger log = Logger.getLogger(MarklinControlStation.class.getName());
        final Handler tap = LogTap.messagesInto(logged);

        try
        {
            Files.write(setup.toPath(), "{ broken".getBytes(StandardCharsets.UTF_8));
            Components.run(() -> MainWindow.setSession(ui, null));
            log.addHandler(tap);

            assertNull(ui.getAutonomySession(), "precondition: the damaged setup was read");
            assertFalse(logged.isEmpty(), "precondition: a setup that cannot be read is not logged");

            open(train);
            logged.clear();

            for (int look = 0; look < 5; look++) SettingsWindow.tick();

            settle();

            assertEquals(logged.toString(), "[]", "the window's looks filled the log");
        }
        finally
        {
            log.removeHandler(tap);
            SettingsWindow.closeIfOpen();
            Files.write(setup.toPath(), whole);
            Components.run(() -> MainWindow.setSession(ui, session));
        }
    }

    private static final String LONG_NAME = "Hauptbahnhof Gleis 12 Richtung Norden (Abstellgruppe Osthof)";

    /**
     * A station name too long for its row is cut before the row's mark, with the whole name as its tooltip, whether it
     * comes under the open window or the window opens on it, and no other row moves.  A short name is whole, without one.
     *
     * MUTATION: in `AutonomyTab`, leave the location its own preferred width, or leave out the `fill` of its row, or show
     * its tooltip always, and this fails.
     */
    @Test(timeOut = 180000)
    public void testALongStationNameIsCutOnItsRow() throws Exception
    {
        final String was = session.stations().describeTile(square);

        open(train);

        final String others = otherRows();

        assertCut(was, false);
        named(LONG_NAME);
        SettingsWindow.tick();
        assertCut(LONG_NAME, true);
        assertEquals(otherRows(), others, "the long name moved another row");

        SettingsWindow.closeIfOpen();
        open(train);
        assertCut(LONG_NAME, true);
        assertEquals(otherRows(), others, "opened on the long name, another row stands elsewhere");

        named(was);
        SettingsWindow.tick();
        assertCut(was, false);
    }

    private void named(String name)
    {
        Components.run(() ->
        {
            session.stations().setPointName(square, name);
            ui.rebuildRunningLayoutFromSetup();
        });
        settle();
    }

    /** Where the other rows and the marks stand. */
    private static String otherRows()
    {
        return SettingsWindow.boundsOf(SettingsWindow.part("autonomy.length", JSpinner.class)) + " "
            + SettingsWindow.boundsOf(SettingsWindow.part("autonomy.departure", JComboBox.class)) + " "
            + SettingsWindow.boundsOf(button()) + " " + marks();
    }

    private static void assertCut(String name, boolean cut)
    {
        Components.run(() ->
        {
            JComboBox<?> text = location();
            int[] room = wantedAndHad();

            assertEquals(text.getSelectedItem().toString(), name);
            assertTrue(cut ? room[1] < room[0] : room[1] >= room[0], "the name has " + room[1] + " of " + room[0]);
            assertEquals(plain(String.valueOf(text.getToolTipText())), cut ? name : "null", "the name's tooltip");

            int gap = marks().iterator().next() - text.getX() - text.getWidth();

            assertTrue(gap >= 0 && gap < 20, "the name's room ends " + gap + " px before its mark");
        });
    }

    /** The tab's (i) marks, from the top. */
    private static List<JLabel> markLabels()
    {
        return Components.onTheEventThread(() ->
        {
            List<JLabel> out = Components.all(tab(), JLabel.class, l -> l.getIcon() != null);

            out.sort(java.util.Comparator.comparing(JLabel::getY));

            assertEquals(out.size(), 7, "the tab's marks");

            return out;
        });
    }

    /** The marks' left edges, each place once. */
    private static Set<Integer> marks()
    {
        Set<Integer> out = new TreeSet<>();

        for (JLabel mark : markLabels()) out.add(mark.getX());

        return out;
    }

    private static Container tab()
    {
        return location().getParent();
    }

    @DataProvider(name = "languages")
    public Object[][] languages()
    {
        Object[][] out = new Object[LanguageFit.LANGUAGES.length][];

        for (int i = 0; i < out.length; i++) out[i] = new Object[] {LanguageFit.LANGUAGES[i]};

        return out;
    }

    /**
     * Change Direction has one place whichever way a train on the railway faces, or where that is not known, and the word
     * before it is whole.  With the train taken off, the button alone stands at the fields' left edge and the location's
     * words are whole.  The marks are one column, which never moves.
     *
     * MUTATION: in `AutonomyTab.facingLine`, leave out the width of the facing, or of the line, or the null among the words
     * measured, or `setVisible` out of `followFacing`, and this fails.
     */
    @Test(dataProvider = "languages", timeOut = 180000)
    public void testTheButtonStaysInItsPlace(String language) throws Exception
    {
        LanguageFit.speak(language);

        try
        {
            open(train);

            final Set<Integer> column = marks();
            final int fields = SettingsWindow.part("autonomy.length", JSpinner.class).getX();
            final int place = Components.onTheEventThread(() -> left(button(), tab()));

            assertEquals(column.size(), 1, "the marks stand at " + column);
            assertTrue(place > fields + 12, "the button is at " + place + ", the facing's left edge at " + fields);

            for (Side side : new Side[] {Side.E, Side.N, null, Side.S, Side.W})
            {
                final TileKey stand = side == null ? square : squareFacing(side);

                onTheSetupAlone(() ->
                {
                    session.trains().placeLocomotive(stand, train);
                    session.trains().setFacing(stand, side);
                });
                SettingsWindow.tick();

                assertEquals(says(), facing(side, stand), "precondition: the train does not stand so");
                assertEquals(Components.onTheEventThread(() -> left(button(), tab())), Integer.valueOf(place),
                    "the button moved with " + side);
                assertEquals(marks(), column, "the marks moved with " + side);
                assertWhole(SettingsWindow.part("autonomy.facing", JLabel.class), 12);
            }

            onTheSetupAlone(() -> session.trains().placeLocomotive(session.trains().squareOfTrain(train), null));
            SettingsWindow.tick();

            assertEquals(says(), nowhere(), "precondition: the train still stands somewhere");
            Components.run(() -> assertTrue(wantedAndHad()[0] <= wantedAndHad()[1], "cut: " + Arrays.toString(wantedAndHad())));
            assertEquals(Components.onTheEventThread(() -> left(button(), tab())), Integer.valueOf(fields),
                "the lone button's left edge and the fields'");
            assertEquals(marks(), column, "the marks moved with the train off the railway");
        }
        finally
        {
            SettingsWindow.closeIfOpen();
            LanguageFit.speak("en");
        }
    }

    /** The words are whole, with a gap after them, and so is Change Direction. */
    private static void assertWhole(JLabel words, int gap)
    {
        Components.run(() ->
        {
            assertTrue(words.getWidth() >= words.getUI().getPreferredSize(words).width + gap, "cut: " + words.getText());
            assertEquals(button().getWidth(), button().getPreferredSize().width, "the button's width");
        });
    }

    /** A free station where a train can face this way, or the train's own. */
    private TileKey squareFacing(Side side)
    {
        for (TileKey at : session.getStore().getNamedTiles())
        {
            if (session.getStore().isStation(at) && session.trains().facingChoices(at).size() == 2
                && session.trains().facingChoices(at).contains(side)
                && (at.equals(square) || session.trains().trainStanding(at) == null)) return at;
        }

        throw new AssertionError("precondition: no free station lets a train face " + side);
    }

    /**
     * The Location's mark says where the location is changed, in the words of the track diagram's own right-click menu:
     * the item that puts another train on a free station, and the one that takes this train off its own.
     *
     * MUTATION: name another item in the Location's row, or the two the other way round, and this fails.
     */
    @Test(dataProvider = "languages", timeOut = 180000)
    public void testTheLocationsMarkNamesTheMenusItems(String language) throws Exception
    {
        final TileKey free = squareFacing(Side.E).equals(square) ? squareFacing(Side.N) : squareFacing(Side.E);

        LanguageFit.speak(language);

        try
        {
            open(train);

            final String says = plain(Components.onTheEventThread(() -> markLabels().get(4).getToolTipText()));

            assertEquals(says, I18n.f("loc.ui.settingsLocationHint", itemOf(free, "autosetup.ui.menuPlaceAnotherHere"),
                itemOf(square, "layout.ui.menuRemoveLocomotive")));
        }
        finally
        {
            Mouse.closeMenus();
            SettingsWindow.closeIfOpen();
            LanguageFit.speak("en");
        }
    }

    /** The words of this item as the track diagram's menu on a square shows it. */
    private String itemOf(TileKey at, String key) throws Exception
    {
        JMenuItem item = (JMenuItem) Components.withText(StationDoors.diagramMenu(ui, at), I18n.f(key, train));

        assertNotNull(item, "precondition: the menu has no " + I18n.f(key, train));

        return item.getText();
    }

    /**
     * Facing comes after Active and Location last under its heading.  Label, text and button of the Facing row stand on one
     * baseline, as do Location's label and text, both texts at the left edge of the fields above; the Facing row is no
     * taller than its neighbors.
     *
     * MUTATION: put the button in `AutonomyTab.facingLine` a pixel off, or Location before Facing, and this fails.
     */
    @Test(dataProvider = "languages", timeOut = 180000)
    public void testTheRowIsInLine(String language) throws Exception
    {
        LanguageFit.speak(language);

        try
        {
            open(train);

            Components.run(() ->
            {
                JLabel text = SettingsWindow.part("autonomy.facing", JLabel.class);
                JComponent length = SettingsWindow.part("autonomy.length", JSpinner.class);
                JComponent functions = SettingsWindow.part("autonomy.departure", JComboBox.class);
                Container tab = tab();
                JComponent name = named(tab, "autosetup.ui.trainFacing");
                JComponent above = SettingsWindow.part("autonomy.active", JCheckBox.class);
                JComponent below = named(tab, "loc.ui.settingsAutonomyFunctionsHeading");

                assertTrue(above.getY() < name.getY() && name.getY() < location().getY() && location().getY() < below.getY(),
                    "the rows stand at " + above.getY() + ", " + name.getY() + ", " + location().getY() + ", " + below.getY());

                assertEquals(baseline(button(), tab), baseline(text, tab), "the button's label and the facing");
                assertEquals(baseline(name, tab), baseline(text, tab), "the row's name and the facing");
                assertEquals(baseline(named(tab, "loc.ui.settingsLocation"), tab), baseline(location(), tab),
                    "the location's name and the location");
                assertEquals(left(text, tab), left(length, tab), "the facing's left edge and the length's");
                assertEquals(location().getX(), left(length, tab), "the location's left edge and the length's");
                assertTrue(button().getParent().getHeight() <= Math.max(length.getHeight(), functions.getHeight()),
                    "the row is " + button().getParent().getHeight() + " high, its neighbors " + length.getHeight()
                    + " and " + functions.getHeight());
            });
        }
        finally
        {
            SettingsWindow.closeIfOpen();
            LanguageFit.speak("en");
        }
    }

    private static JComponent named(Container tab, String key)
    {
        return Components.all(tab, JLabel.class, l -> I18n.t(key).equals(l.getText())).get(0);
    }

    private static int baseline(JComponent part, Component in)
    {
        return SwingUtilities.convertPoint(part, 0, part.getBaseline(part.getWidth(), part.getHeight()), in).y;
    }

    private static int left(JComponent part, Component in)
    {
        return SwingUtilities.convertPoint(part, 0, 0, in).x;
    }
}
