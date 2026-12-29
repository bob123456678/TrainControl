package regression;

import java.awt.Component;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;
import static support.Answering.answeringYes;
import static support.AutonomyPanel.closeTheEditor;
import static support.AutonomyPanel.openTheEditorFor;
import static support.LogTap.logged;
import static support.Questions.before;
import static support.SetupImport.importFromTheMenu;
import static support.StandingTrain.aPathAwayFromASplitSquare;
import static support.StandingTrain.dispatchATrain;
import static support.StandingTrain.pointsHeldBy;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.SkipException;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.RunControl;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.Route;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus;
import org.traincontrol.gui.autonomy.AutonomyOverlayToggle;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layout.LayoutMenus;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.DiskState;
import support.EditorWindow;
import support.MainWindow;
import support.Menus;
import support.NoExit;
import support.Questions;
import support.Reflect;
import support.SandboxedWindow;
import support.SettingsWindow;
import support.Settle;
import support.StandingTrain;
import support.StationDoors;
import support.TurnsOwed;

/**
 * No setup edit is made while trains run, at any door (Adam: *"There should be no setup edit possible during a run"*),
 * and nothing written for a train under way moves it off its path.  Its own class so the import door's class stays
 * within its heap; the window, dispatch and answering helpers are shared with that class.
 *
 * @author Adam
 */
public class testNoSetupEditDuringARun
{
    /**
     * The pages an old-file import says it left out stay out when the import then fails (OB-302): the exclusion is the
     * setup's shared half, so the import's rollback must not undo it.  "4 - Combined" repeats "1 - Main"'s sensors and
     * is put back as a page nobody has decided about.
     *
     * MUTATION: take the snapshot before the exclusion again, and this fails.
     */
    @Test
    public void testAPageTheImportLeftOutStaysOutWhenTheFileFails() throws Exception
    {
        final File mt491 = new File("test/autonomy_formats/autonomy-2.7.4c.json");

        assertTrue(mt491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        final String combined = "4 - Combined";

        File broken = File.createTempFile("tc-broken-autonomy", ".json");

        JSONObject file = DiskState.json(mt491);

        file.put("timetable", new JSONObject());

        Files.write(broken.toPath(), file.toString().getBytes(StandardCharsets.UTF_8));

        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession opened = ui.getAutonomySession();

            assertTrue(opened.getStore().getExcludedPages().contains(combined), "precondition: the frozen railway does not"
                + " leave " + combined + " out: " + opened.getStore().getExcludedPages());

            final Set<String> kept = keptDespiteRepeats(opened);

            // BACK IN, AND UNDECIDED: turned on, then the record that somebody turned it on taken away again
            Components.run(() ->
            {
                opened.setPageExcluded(combined, false);

                kept.remove(combined);
            });

            assertFalse(opened.getStore().getExcludedPages().contains(combined)
                || opened.getStore().getPagesKeptDespiteRepeats().contains(combined),
                "precondition: " + combined + " is not a page nobody has decided about");

            List<String> said = importFromTheMenu(ui, broken, "OB-302 broken");

            assertTrue(said.contains(I18n.f("autosetup.ui.infoPagesExcludedForSensors", 1, combined)),
                "precondition: the import did not say it left " + combined + " out: " + said);

            String unreadable = before(I18n.t("autosetup.ui.errorImportUnreadable"), "{0}");

            assertTrue(said.stream().anyMatch(message -> message.startsWith(unreadable)),
                "precondition: the import did not fail after the exclusion: " + said);

            AutonomySession session = ui.getAutonomySession();

            assertTrue(session.getStore().getExcludedPages().contains(combined), "the import said it left " + combined
                + " out of autonomy and then, failing, put it back in without a word (OB-302): "
                + session.getStore().getExcludedPages());
        }, ui ->
        {
            if (!broken.delete()) broken.deleteOnExit();
        });
    }

    /**
     * The store's own record of the pages somebody turned back on, which has no door to take a page off it (OB-302).
     */
    @SuppressWarnings("unchecked")
    private static Set<String> keptDespiteRepeats(AutonomySession session) throws Exception
    {
        return (Set<String>) Reflect.get(session.getStore().getClass(), session.getStore(), "keptDespiteRepeats");
    }

    /**
     * No train is sent from the Auto tab while the editor is open.  Start, Execute Timetable, Return Home and the
     * diagram's menu already refuse; the Auto tab's double-click must too, or an editor opened at rest stays open for
     * the run it sent and a square clicked in it writes the setup against the running railway.
     *
     * MUTATION: take the editor question out of the Auto tab's double-click, and this fails.
     */
    @Test
    public void testTheAutoTabSendsNoTrainWhileTheEditorIsOpen() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            // THE EDITOR, opened at rest on a square of the main page
            final TileKey square = aSquareOnTheMainPage(session);

            assertNotNull(square, "precondition: no square on the main page");

            openTheEditorFor(ui, square, Collections.emptyList());

            assertTrue(ui.editorWindows().isLayoutEditorOpen(), "precondition: the editor did not open");

            // THE AUTO TAB'S LIST OF PATHS for a standing train, as the window built it
            final OfferedPaths offered = anAutoTabListOfPaths(ui);
            final Locomotive sent = offered.train;

            try (Answering answering = sayingYes())
            {
                // THE DOUBLE-CLICK, through the list's own listener
                Components.run(offered::doubleClickTheFirst);

                final Layout railway = ui.getModel().getAutoLayout();

                Settle.until(() -> railway.runs().isAlreadyUnderway(sent), 5000);

                Components.drain(6);

                assertFalse(railway.runs().isAlreadyUnderway(sent),
                    "the Auto tab sent " + sent.getName() + " with the editor open - the editor then stays open"
                        + " through the run, and a square clicked in it edits the setup under the trains (RLV12-B1)");

                assertTrue(answering.asked().contains(I18n.t("autosetup.ui.menuEditorOpen")), "the Auto tab did not"
                    + " say why it sent nothing: " + answering.asked());
            }
        }, testNoSetupEditDuringARun::stopAndCloseTheEditor);
    }

    /** The first square of the setup on the main page, or null. */
    private static TileKey aSquareOnTheMainPage(AutonomySession session)
    {
        for (TileKey tile : session.getGraph().getTiles().keySet())
        {
            if ("1 - Main".equals(tile.getPage())) return tile;
        }

        return null;
    }

    /** Stops every train a claim sent, and ends the threads driving them. */
    private static void stopWhatTheClaimSent(TrainControlUI ui)
    {
        Layout railway = ui == null || ui.getModel() == null ? null
            : ui.getModel().getAutoLayoutIfLoaded();

        if (railway != null) railway.stopLocomotives();

        for (Map.Entry<Thread, StackTraceElement[]> t : Thread.getAllStackTraces().entrySet())
        {
            for (StackTraceElement e : t.getValue())
            {
                if ("executePath".equals(e.getMethodName()))
                {
                    t.getKey().interrupt();

                    break;
                }
            }
        }
    }

    private static void stopAndCloseTheEditor(TrainControlUI ui) throws Exception
    {
        stopWhatTheClaimSent(ui);

        if (ui != null) closeTheEditor(ui);
    }

    /** Presses every question's first button: Yes, or a message's OK. */
    private static Answering sayingYes()
    {
        return Answering.start(question -> null);
    }

    /** The same, with the armed routes' question counted as asked already. */
    private static Answering sayingYesPastTheRoutes(TrainControlUI ui)
    {
        MainWindow.set(ui, "conditionalRouteWarningShown", true);

        return sayingYes();
    }

    /** Marks autonomy busy with nothing moving, as Return Home's planning leaves it; nothing without a window. */
    private static void autonomyIsBusy(TrainControlUI ui, boolean busy) throws Exception
    {
        if (ui != null) Reflect.setRun(ui, "stagingFlowActive", busy);
    }

    /** The railway's first point that is so, or null. */
    private static Point firstPoint(Layout railway, Predicate<Point> which)
    {
        return railway.getPoints().stream().filter(which).findFirst().orElse(null);
    }

    /**
     * The diagram's own Edit Locomotive item, opened at rest and clicked after a run began, opens Locomotive Settings,
     * whose Autonomy tab writes into the setup: it opens locked and says so, and a Save leaves the setup's copy of the
     * train as it was.  No factory builds the item, so the factories' refusal does not cover it.
     *
     * MUTATION: have `LocomotiveEditRule.why` ignore a run, and this fails.
     */
    @Test
    public void testTheDiagramsEditLocomotiveRefusesOnceTrainsRun() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final String inUse = session.getStore().getActiveConfiguration();
            final Layout railway = ui.getModel().getAutoLayout();

            // A STATION WITH A STANDING TRAIN
            final Point at = firstPoint(railway, p -> p.isDestination() && p.getCurrentLocomotive() != null
                && session.getStationIndex().squareOf(p.getName()) != null);

            assertNotNull(at, "precondition: no station with a train standing on it");

            final TileKey square = session.getStationIndex().squareOf(at.getName());
            final String standing = at.getCurrentLocomotive().getName();

            // THE DIAGRAM'S MENU, BUILT AT REST, as showFor builds it
            final JMenuItem edit = theEditLocomotiveItem(ui, square, at);

            // WHAT THE TAB WRITES: an old setup's own copy of the train, which a Save would change
            final JSONObject points = session.getStore().getConfiguration(inUse).getJSONObject("points");
            final int length = ui.getModel().getLocByName(standing).getTrainLength() == null ? 0
                : ui.getModel().getLocByName(standing).getTrainLength();

            points.getJSONObject(square.toString()).put("loc", new JSONObject().put("name", standing)
                .put("trainLength", length + 5));

            // THEN A RUN BEGINS - another train
            final Object[] dispatched = dispatchATrain(ui, standing);

            answeringYes(edit::doClick);

            assertNotNull(SettingsWindow.awaited(), "the diagram's Edit Locomotive, clicked during a run, opened"
                + " no Locomotive Settings");
            assertEquals(SettingsWindow.tabShowing(), LocomotiveSettingsWindow.Tab.AUTONOMY.ordinal(),
                "the diagram's Edit Locomotive did not open the Autonomy tab");

            Components.run(() -> SettingsWindow.part("autonomy.length", JSpinner.class).setValue(length + 1));

            assertEquals(Components.onTheEventThread(SettingsWindow.part("settings.strip",
                JLabel.class)::getText), I18n.t("loc.ui.settingsAutonomyStrip"), "Locomotive Settings,"
                + " opened during a run, does not say it is locked");

            answeringYes(() -> SettingsWindow.save().doClick());

            JSONObject after = points.getJSONObject(square.toString()).getJSONObject("loc");

            assertEquals(after.optInt("trainLength", -1), length + 5, "the Autonomy tab, opened from the diagram's Edit"
                + " Locomotive while " + dispatched[0] + " was under way, wrote " + standing + "'s length into the setup -"
                + " no setup edit is made during a run (RLV12-C3): " + after);
        }, ui ->
        {
            SettingsWindow.closeIfOpen();

            stopWhatTheClaimSent(ui);
        });
    }

    /**
     * A tail question answered once trains run writes nothing, and the log says why.  The question can wait on the
     * diagram while Start or a hand send goes unrefused; every door takes where to write from `whereTheAnswerGoes`, so
     * that is where the answer is dropped.
     *
     * MUTATION: let `whereTheAnswerGoes` answer while trains run, and this fails.
     */
    @Test
    public void testATailAnsweredOnceTrainsRunIsNotWritten() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();

            // A STANDING TRAIN, with the side and the road the placement left
            final Point at = firstPoint(railway, p -> p.isDestination() && p.getCurrentLocomotive() != null);

            assertNotNull(at, "precondition: no station with a train standing on it");

            final Locomotive standing = at.getCurrentLocomotive();
            final String side = at.getArrivedFrom();
            final List<Edge> road = at.getArrivedAlong();

            assertEquals(TailCrossedPrompt.whereTheAnswerGoes(railway, at, standing, side, road, true),
                at, "precondition: at rest, the answer about " + standing.getName() + " does not go to " + at.getName());

            final Object[] dispatched = dispatchATrain(ui, standing.getName());

            assertTrue(at.getCurrentLocomotive() == standing, "precondition: the dispatch moved " + standing.getName());

            assertEquals(TailCrossedPrompt.whereTheAnswerGoes(railway, at, standing, side, road, true),
                null, "a tail question about " + standing.getName() + " answered once " + dispatched[0] + " was under way"
                + " was written into the setup and onto the railway - no setup edit is made during a run (RLV12-C3)");

            String before = logged();

            TailCrossedPrompt.noteADroppedAnswer(ui.getModel(), standing.getName(), at.getName(),
                TailCrossedPrompt.Answer.NOT_ASKED);

            String said = logged().substring(before.length());

            assertTrue(said.contains(I18n.f("autolayout.ui.logTailAnswerDroppedRunning", standing.getName(), at.getName())),
                "the log did not say the answer was dropped because trains began running: " + said);
        }, testNoSetupEditDuringARun::stopWhatTheClaimSent);
    }

    /**
     * Following a direction change leaves a train under way on its path.  `moveOntoFacingCopy` stands a train on
     * another copy of its square, which sweeps it off every other point; the rule that stops it is in that primitive,
     * so `flipFacing` is covered too.
     *
     * MUTATION: stand a train under way on another copy, and this fails.
     */
    @Test
    public void testFollowingADirectionChangeLeavesATrainUnderWayOnItsPath() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final Layout railway = ui.getModel().getAutoLayout();

            final Locomotive train = sendATrainFromASquareWithTwoFacings(railway, session);

            final int before = pointsHeldBy(railway, train);

            assertTrue(before >= 2, "precondition: " + train.getName() + " under way holds " + before + " points");

            Components.run(() -> session.trains().flipFacing(train.getName(), railway));

            assertEquals(pointsHeldBy(railway, train), before, "following a direction change stood " + train.getName()
                + ", under way, on another copy of a square on its path - sweeping it off the rest of its path, which then"
                + " reads free (RLV12-C4)");
        }, testNoSetupEditDuringARun::stopWhatTheClaimSent);
    }

    /**
     * A direction change followed after a run began writes nothing.  The Central Station's thread decides at rest and
     * posts the work to the event thread, where a hand send queued ahead may be under way, so the posted work asks
     * again.
     *
     * MUTATION: let the posted work follow the change while trains run, and this fails.
     */
    @Test
    public void testADirectionChangeFollowedOnceTrainsRunWritesNothing() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final String inUse = session.getStore().getActiveConfiguration();
            final Layout railway = ui.getModel().getAutoLayout();

            final Locomotive train = sendATrainFromASquareWithTwoFacings(railway, session);

            final String before = session.getStore().getConfiguration(inUse).toString();

            final Object moved = Components.onTheEventThread(() -> MainWindow.call(ui, "followTheTurn",
                train.getName()));

            assertEquals(moved, null, "a direction change followed while " + train.getName() + " was under way wrote"
                + " its facing on " + moved + " into the setup - no setup edit is made during a run (RLV12-C4)");

            assertEquals(session.getStore().getConfiguration(inUse).toString(), before, "a direction change followed during"
                + " a run changed the setup (RLV12-C4)");
        }, testNoSetupEditDuringARun::stopWhatTheClaimSent);
    }

    /**
     * Sends a standing train on a square with two facings off along a path away, and waits until it is under way (on a
     * sensor nothing here sets).  Returns the train.
     */
    private static Locomotive sendATrainFromASquareWithTwoFacings(Layout railway,
        AutonomySession session) throws Exception
    {
        Point at = null;
        List<Edge> path = null;

        for (Point p : railway.getPoints())
        {
            Locomotive l = p.getCurrentLocomotive();

            if (at != null || l == null || railway.runs().isAlreadyUnderway(l)) continue;

            TileKey square = session.getStationIndex().squareOf(p.getName());

            if (square == null || session.trains().facingChoices(square).size() != 2) continue;

            List<Edge> away = null;

            for (List<Edge> candidate : railway.getPossiblePaths(l, false))
            {
                if (away == null && candidate != null && candidate.size() >= 2 && candidate.get(0).getStart() == p)
                {
                    away = candidate;
                }
            }

            if (away == null) continue;

            at = p;
            path = away;
        }

        assertNotNull(at, "precondition: no standing train on a square with two facings, with a path away");

        final Locomotive train = at.getCurrentLocomotive();
        final List<Edge> route = path;

        Thread driving = new Thread(() -> railway.executePath(route, train, 30, null), "dispatched by the claim");

        driving.setDaemon(true);
        driving.start();

        Settle.until(() -> railway.getActiveLocomotives().containsKey(train) || !driving.isAlive(), 60000);

        Thread.sleep(1000);

        assertTrue(railway.runs().isAlreadyUnderway(train), "precondition: " + train.getName() + " did not get under way");

        return train;
    }

    /**
     * Every kind of setup item on the diagram refuses once trains run - a plain item, a check box, a choice of one and
     * a direction - each in its own factory, so a refusal lost from one must turn this red.
     *
     * MUTATION: take the refusal out of any one factory, and this fails.
     */
    @Test
    public void testEveryKindOfSetupItemRefusesOnceTrainsRun() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final Layout railway = ui.getModel().getAutoLayout();

            // A STATION, and a square with branches: their setup menus, opened at rest
            final Point stop = firstPoint(railway, p -> p.isDestination()
                && session.getStationIndex().squareOf(p.getName()) != null);

            assertNotNull(stop, "precondition: no station on his railway");

            final JPopupMenu[] menu = new JPopupMenu[2];
            final TileKey station = session.getStationIndex().squareOf(stop.getName());

            Components.run(() -> menu[0] = ui.buildAutonomyTileMenu(station));

            TileKey branches = null;
            JMenuItem plain = null;
            JMenuItem direction = null;

            for (TileKey tile : session.getGraph().getTiles().keySet())
            {
                if (branches != null || !"1 - Main".equals(tile.getPage()) || session.directions().getRoutes(tile).size() < 2) continue;

                final TileKey candidate = tile;

                Components.run(() -> menu[1] = ui.buildAutonomyTileMenu(candidate));

                JMenuItem all = uncheckedItem(menu[1], JMenuItem.class, I18n.t("autosetup.ui.menuRouteNone"));
                JMenuItem one = uncheckedItem(menu[1], JRadioButtonMenuItem.class,
                    I18n.t("autosetup.ui.menuRouteNone"));

                if (all != null && one != null)
                {
                    branches = tile;
                    plain = all;
                    direction = one;
                }
            }

            assertNotNull(branches, "precondition: no square on the main page whose menu sets all branches and one");

            // Station Settings, opened at rest
            Components.run(() -> Components.withText(menu[0], I18n.t("autosetup.ui.menuStationSettings")).doClick());

            final StationSettingsWindow settings = StationDoors.showing(StationSettingsWindow.class);

            assertNotNull(settings, "precondition: the setup menu of " + station + " does not open Station Settings");

            final Object[][] controls = {
                {"a check box (Full Autonomy)", "station.fullAutonomy"},
                {"a box (Stop)", "station.stops"},
                {"a choice of one (Changing Direction)", "station.turnMust"},
                {"a preset (Terminus)", "station.preset.TERMINUS"}};

            // THEN A RUN BEGINS
            final Object[] dispatched = dispatchATrain(ui, null);

            final Object[][] clicks = {
                {"a plain item (all branches: " + I18n.t("autosetup.ui.menuRouteNone") + ")", plain, branches},
                {"a direction (" + direction.getText() + ")", direction, branches}};

            try (Answering answering = sayingYes())
            {
                for (Object[] click : clicks)
                {
                    final TileKey square = (TileKey) click[2];
                    final String before = setupOf(session, square);
                    final List<String> said = saidWhile(answering, ((JMenuItem) click[1])::doClick);

                    assertEquals(setupOf(session, square), before, click[0] + " of the setup menu, opened at rest,"
                        + " wrote the setup when clicked while " + dispatched[0] + " was under way - no setup edit is"
                        + " made during a run (RLV12-C7): " + said);

                    assertTrue(said.contains(I18n.t("ui.main.errorNoEditsWhileRunning")), click[0] + " of the setup"
                        + " menu, clicked during a run, did not say why it did nothing: " + said);

                    assertFalse((Boolean) Reflect.getRun(ui, "setupEditDeclinedDuringRun"), click[0] + " of the setup"
                        + " menu, clicked during a run, left an edit waiting against the running railway");
                }

                // A window opened at rest, in the second before it notices the run: its doors refuse by themselves
                for (Object[] control : controls)
                {
                    final AbstractButton button = StationDoors.part(settings, (String) control[1],
                        AbstractButton.class);
                    final String before = setupOf(session, station);

                    final List<String> said = saidWhile(answering, () -> StationDoors.fireThoughGrayed(button));

                    assertEquals(setupOf(session, station), before, control[0] + " of Station Settings, opened at"
                        + " rest, wrote the setup when pressed while " + dispatched[0] + " was under way (FR-111): "
                        + said);

                    assertTrue(said.contains(I18n.t("ui.main.errorNoEditsWhileRunning")), control[0] + " of Station"
                        + " Settings, pressed during a run, did not say why it did nothing: " + said);
                }

                // And within a second it says so, gray
                assertTrue(Components.waitFor(settings::isReadOnly, 5000), "Station Settings did not go read-only");

                Components.settle();

                for (Object[] control : controls)
                {
                    assertFalse(StationDoors.live(settings, (String) control[1]), control[0] + " of Station Settings is"
                        + " live during a run");
                }

                assertTrue(Components.named(settings, "station.strip", JLabel.class).isVisible(),
                    "Station Settings does not say why it is read-only");
            }
        }, ui ->
        {
            stopWhatTheClaimSent(ui);

            if (ui != null) Reflect.setRun(ui, "setupEditDeclinedDuringRun", false);
        });
    }

    /** The first item anywhere in this menu with this text, of exactly this class, that is not selected; or null. */
    private static JMenuItem uncheckedItem(JPopupMenu menu, Class<? extends JMenuItem> kind, String text)
    {
        return Components.find(menu, JMenuItem.class, item -> item.getClass() == kind && text.equals(item.getText())
            && !item.isSelected());
    }

    /** Does this on the event thread, and returns what was asked meanwhile. */
    private static List<String> saidWhile(Answering answering, Components.Action click) throws Exception
    {
        final int before = answering.asked().size();

        Components.run(click);
        Components.drain(6);

        return answering.asked().subList(before, answering.asked().size());
    }

    /** What the setup says of a square: its record in the configuration in use, and each of its routes' directions. */
    private static String setupOf(AutonomySession session, TileKey square)
    {
        JSONObject points = session.getStore().getConfiguration(session.getStore().getActiveConfiguration())
            .optJSONObject("points");

        StringBuilder out = new StringBuilder(String.valueOf(points == null ? null : points.opt(square.toString())));

        for (TileGraph.RouteId route : session.directions().getRoutes(square).keySet())
        {
            out.append(' ').append(route).append('=').append(session.getGraph().getDirection(square, route));
        }

        return out.toString();
    }

    /**
     * A turn owed to a train still locking its path from where it turned is not written.  The rule asks
     * `isAlreadyUnderway`, which also counts a train that has claimed its path and not yet set off.
     *
     * MUTATION: ask only whether the train is running, and this fails.
     */
    @Test
    public void testATurnOwedToATrainStillLockingItsPathIsNotWritten() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final Layout railway = ui.getModel().getAutoLayout();

            // A STANDING TRAIN ON A SPLIT SQUARE whose recorded side has a copy of its own, not this one, and a path away
            final List<Edge> route = aPathAwayFromASplitSquare(session, railway);

            assertNotNull(route, "precondition: no standing train on a split square whose side has another copy, with a"
                + " path away");

            final Point at = route.get(0).getStart();

            final Locomotive train = at.getCurrentLocomotive();

            Map<String, String> owed = new HashMap<>();

            owed.put(train.getName(), at.getName());

            railway.journeys().restoreReversalsOnArrival(owed);

            // IT CLAIMS ITS PATH from where it turned, and has not set off
            assertTrue(railway.configureAndLockPath(route, train), "precondition: " + train.getName() + "'s path would not"
                + " lock");

            try
            {
                assertTrue(railway.runs().isAlreadyUnderway(train) && !railway.getActiveLocomotives().containsKey(train),
                    "precondition: " + train.getName() + " is not still locking its path");

                final int before = pointsHeldBy(railway, train);

                assertTrue(before >= 2,
                    "precondition: " + train.getName() + " locking its path holds " + before + " points");

                // AND THE SETUP'S RECORD OF THAT SQUARE, which the rule keeps unwritten where the sweep is refused beneath it
                final String square = session.getStationIndex().squareOf(at.getName()).toString();
                final String inUse = session.getStore().getActiveConfiguration();
                final String recorded = String.valueOf(session.getStore().getConfiguration(inUse).getJSONObject("points")
                    .opt(square));

                TurnsOwed.write(ui);

                assertEquals(pointsHeldBy(railway, train), before,
                    "writing the turns stood " + train.getName() + ", locking its path from where it turned, on"
                        + " another copy of that square - sweeping it off the path it had claimed (RLV12-C7)");

                assertEquals(String.valueOf(session.getStore().getConfiguration(inUse).getJSONObject("points").opt(square)),
                    recorded, "writing the turns wrote a facing for " + train.getName() + " on " + square + ", which it is"
                    + " locking its path away from - it owes nothing until it arrives (RLV11-C3, RLV12-C7)");
            }
            finally
            {
                railway.unlockPath(route, train);
            }
        });
    }

    /**
     * No train is sent from the diagram's destinations while the editor is open (Adam: *"can all the checks go through
     * a single door?"*).  The menu is built only with no editor open, so a menu opened before the editor and clicked
     * after it must still be refused, by the one door both hand doors send through.
     *
     * MUTATION: take the editor question out of the one door, and this fails.
     */
    @Test
    public void testTheDiagramsDestinationsSendNoTrainWhileTheEditorIsOpen() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final Layout railway = ui.getModel().getAutoLayout();

            // A STANDING TRAIN WITH SOMEWHERE TO GO, and the diagram's menu for it - gathered and built at rest, as showFor
            // gathers and builds it
            Point at = null;
            TileKey square = null;
            JMenuItem go = null;

            for (Point p : railway.getPoints())
            {
                if (go != null || !p.isDestination() || p.getCurrentLocomotive() == null) continue;

                final TileKey here = session.getStationIndex().squareOf(p.getName());

                if (here == null) continue;

                JMenuItem found = firstDestination(StationDoors.diagramMenu(ui, here, p));

                if (found != null)
                {
                    at = p;
                    square = here;
                    go = found;
                }
            }

            assertNotNull(go, "precondition: no standing train's menu offers it a destination");

            final Locomotive train = at.getCurrentLocomotive();

            // THEN THE EDITOR OPENS
            openTheEditorFor(ui, square, Collections.emptyList());

            assertTrue(ui.editorWindows().isLayoutEditorOpen(), "precondition: the editor did not open");

            try (Answering answering = sayingYes())
            {
                final JMenuItem item = go;

                Components.run(item::doClick);

                Settle.until(() -> railway.runs().isAlreadyUnderway(train), 5000);

                Components.drain(6);

                assertFalse(railway.runs().isAlreadyUnderway(train),
                    "the diagram's destination " + item.getText() + ", from a menu built before the editor opened,"
                        + " sent " + train.getName() + " with the editor open (RLV12-B1)");

                assertTrue(answering.asked().contains(I18n.t("autosetup.ui.menuEditorOpen")), "the diagram's"
                    + " destination did not say why it sent nothing: " + answering.asked());
            }
        }, testNoSetupEditDuringARun::stopAndCloseTheEditor);
    }

    /** The first destination anywhere in this menu - an item reading "-> " and a station's name. */
    private static JMenuItem firstDestination(JPopupMenu menu)
    {
        return Components.find(menu, JMenuItem.class, item -> !(item instanceof JMenu)
            && String.valueOf(item.getText()).startsWith("-> "));
    }

    /**
     * A send queued ahead of the editor's build is not sent: the event thread is held, as a slow refresh holds it,
     * with the editor's request queued behind it.  The gate finds no editor on its way, so what refuses is the
     * editor's build, which looks at the railway again (testTheGateRefusesWhileAnEditorIsOnItsWay reaches the gate).
     *
     * MUTATION: let the editor's posted build skip its second look at the railway, with the gate seeing only an
     * editor already built, and this fails.
     */
    @Test
    public void testASendQueuedAheadOfTheEditorsBuildIsNotSent() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final TileKey square = aSquareOnTheMainPage(session);

            assertNotNull(square, "precondition: no square on the main page");

            final OfferedPaths offered = anAutoTabListOfPaths(ui);
            final Locomotive sent = offered.train;

            try (Answering answering = sayingYes())
            {
                // THE EVENT THREAD HELD, with the operator's two clicks queued behind it: the double-click, then the editor
                holdTheEventThread(1500);

                SwingUtilities.invokeLater(offered::doubleClickTheFirst);

                SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditor(square,
                    Collections.emptyList()));

                final Layout railway = ui.getModel().getAutoLayout();

                Settle.until(() -> ui.editorWindows().isLayoutEditorOpen()
                    && railway.runs().isAlreadyUnderway(sent), 10000);

                Components.drain(6);

                assertFalse(ui.editorWindows().isLayoutEditorOpen() && railway.runs().isAlreadyUnderway(sent),
                    "a send queued ahead of the editor's build sent " + sent.getName() + ", and the editor then opened"
                        + " over the run - a square clicked in it edits the setup under the trains (RLV13-C2): asked " + answering.asked());
            }
        }, testNoSetupEditDuringARun::stopAndCloseTheEditor);
    }

    /**
     * The one gate counts an editor on its way as open: Edit Layout sets `editorOnItsWay` before it posts the build,
     * and until that has run the gate refuses every door in the editor's own words.  The build's second look is no
     * substitute: a hand send hands its train to a thread, so the railway can still read idle.
     *
     * MUTATION: let the gate see only an editor already built, or let the editor's question forget the editor on its
     * way, and this fails.
     */
    @Test
    public void testTheGateRefusesWhileAnEditorIsOnItsWay() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final String editorsWords = I18n.t("autosetup.ui.menuEditorOpen");

            for (boolean start : new boolean[] {false, true})
            {
                String door = start ? "Start" : "a hand send";

                // THE CONTROL: with no editor asked for, the gate does not answer in the editor's words
                String atRest = askTheGate(ui, false, start);

                assertFalse(editorsWords.equals(atRest), "precondition: with no editor open or asked for, the gate"
                    + " already refused " + door + " for an editor: " + atRest);

                // AN EDITOR ON ITS WAY: asked for, its build posted and not yet run
                assertEquals(askTheGate(ui, true, start), editorsWords, "with the editor asked for and its build"
                    + " not yet run, the one gate let " + door + " through - the train then runs under the editor"
                    + " the build opens (RLV13-C2)");
            }
        }, ui -> MainWindow.set(ui, "editorOnItsWay", false));
    }

    /**
     * Start's worker looks again, at its event-thread moment, for an editor that has come since the press.  An armed
     * route makes the worker ask the operator before it comes back; an editor asked for meanwhile is built while that
     * question waits, so only the worker's look stops the trains starting under it.
     *
     * MUTATION: let Start's worker start the trains without asking again whether an editor has come, and this fails.
     */
    @Test
    public void testStartsWorkerLooksAgainOnceTheEditorHasOpened() throws Exception
    {
        final String probe = "RLV13-C2 armed route";

        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final TileKey square = aSquareOnTheMainPage(session);

            final JButton start = MainWindow.part(ui, "startAutonomy");

            assertTrue(start.isEnabled(), "precondition: Start is not offered on his railway");

            // AN ARMED ROUTE, so Start's worker asks the operator before it comes back to the event thread
            assertTrue(ui.getModel().newRoute(probe, new ArrayList<>(), 0,
                Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
                "precondition: the probe route was not made");

            ((MarklinRoute) ui.getModel().getRoute(probe)).enable();

            try (Answering answering = sayingYes())
            {
                holdTheEventThread(1500);

                SwingUtilities.invokeLater(start::doClick);

                SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditor(square,
                    Collections.emptyList()));

                final String refused = I18n.t("autosetup.ui.menuEditorOpen");

                Settle.until(() -> answering.asked().contains(refused)
                    || ui.editorWindows().isLayoutEditorOpen() && ui.getModel().isAutonomyRunning(), 15000);

                Components.drain(6);

                assertTrue(answering.asked().contains(I18n.t("route.ui.confirmConditionalRoutesActiveProceed")),
                    "precondition: Start's worker did not ask about the armed route, so nothing held it while the"
                        + " editor was built: asked " + answering.asked());

                assertTrue(ui.editorWindows().isLayoutEditorOpen(), "precondition: the editor was not built while"
                    + " Start's worker waited, so this claim did not reach the worker's own look: asked "
                    + answering.asked());

                assertFalse(ui.getModel().isAutonomyRunning(), "Start's worker came back to the event thread with the"
                    + " editor open and started the trains under it (RLV13-C2): asked " + answering.asked());
            }
        }, ui ->
        {
            stopAndCloseTheEditor(ui);

            if (ui != null && ui.getModel().getRoute(probe) != null) ui.getModel().deleteRoute(probe);
        });
    }

    /**
     * Start pressed ahead of the editor's request does not run under the editor: the worker comes back to the event
     * thread for the atomic-routes gate and asks again there.  In this order the build's own second look refuses;
     * testStartsWorkerLooksAgainOnceTheEditorHasOpened holds the worker so that the build runs first.
     *
     * MUTATION: let Start's worker start the trains without asking again whether an editor has come, with the
     * editor's build skipping its second look, and this fails.
     */
    @Test
    public void testStartQueuedAheadOfTheEditorsBuildDoesNotRunUnderIt() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final TileKey square = aSquareOnTheMainPage(session);

            final JButton start = MainWindow.part(ui, "startAutonomy");

            assertTrue(start.isEnabled(), "precondition: Start is not offered on his railway");

            try (Answering answering = sayingYes())
            {
                holdTheEventThread(1500);

                SwingUtilities.invokeLater(start::doClick);

                SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditor(square,
                    Collections.emptyList()));

                // Start has decided once the trains run or the editor's refusal has been said; a hang ends at the bound
                final String editorsWords = I18n.t("autosetup.ui.menuEditorOpen");

                assertTrue(Components.waitFor(() -> ui.getModel().isAutonomyRunning()
                    || answering.asked().contains(editorsWords),
                    15000), "Start neither ran nor was refused: asked " + answering.asked());

                Components.drain(6);

                assertFalse(ui.editorWindows().isLayoutEditorOpen() && ui.getModel().isAutonomyRunning(),
                    "Start, pressed ahead of an editor asked for in the same busy moment, started the trains under the"
                        + " editor (RLV13-C2): asked " + answering.asked());
            }
        }, testNoSetupEditDuringARun::stopAndCloseTheEditor);
    }

    /**
     * An editor asked for at rest is not built over a run that began before its build ran, and the Edit button comes
     * back.  Return Home's planning stands in for the run: it makes the window busy with nothing yet moving.
     *
     * MUTATION: let the posted build open the editor without asking again, and this fails.
     */
    @Test
    public void testAnEditorIsNotBuiltOverARunBegunBeforeItsBuild() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final TileKey square = aSquareOnTheMainPage(session);

            try (Answering answering = sayingYes())
            {
                // THE REQUEST, and then - before its posted build runs - a run begins
                Components.run(() ->
                {
                    ui.editorWindows().openAutonomyEditor(square, Collections.emptyList());

                    autonomyIsBusy(ui, true);
                });

                Components.drain(10);

                Thread.sleep(1000);

                Components.drain(6);

                assertFalse(ui.editorWindows().isLayoutEditorOpen(), "an editor asked for at rest was built over a run"
                    + " that began before its build ran (RLV13-C2)");

                assertTrue(answering.asked().contains(I18n.t("ui.main.errorNoEditsWhileRunning")), "the editor's"
                    + " build, refused once a run had begun, did not say why: " + answering.asked());

                assertTrue(MainWindow.control(ui, "editLayoutButton").isEnabled(), "the editor's build refused, and"
                    + " did not give the Edit button back");
            }
        }, ui ->
        {
            autonomyIsBusy(ui, false);

            if (ui != null) closeTheEditor(ui);
        });
    }

    /**
     * Presses the editor's button with the gate's question queued before its handler, as a click on the main window is
     * while the handler runs; returns what the gate said, waiting up to 10 seconds for it.
     */
    private static String theGateSaidWhilePressing(TrainControlUI ui, LayoutEditor editor, String button)
    {
        final String[] said = {"not asked"};

        Components.run(() ->
        {
            SwingUtilities.invokeLater(() -> said[0] = theGateSays(ui, true));

            EditorWindow.call(editor, button, (Object) null);
        });

        Settle.until(() -> !"not asked".equals(said[0]), 10000);

        return said[0];
    }

    /** The Edit Locomotive item of the diagram's menu at the square, built as showFor builds it. */
    private static JMenuItem theEditLocomotiveItem(TrainControlUI ui, TileKey square, Point at) throws Exception
    {
        final JMenuItem edit = Menus.find(StationDoors.diagramMenu(ui, square, null),
            I18n.f("autolayout.ui.menuEditLocomotive", at.getCurrentLocomotive().getName()));

        assertNotNull(edit, "precondition: the diagram's menu at " + square + " has no Edit Locomotive item");

        return edit;
    }

    /** An Auto tab card's list, offering its standing train a path. */
    private static OfferedPaths anAutoTabListOfPaths(TrainControlUI ui)
    {
        final OfferedPaths[] offered = new OfferedPaths[1];

        Settle.until(() -> (offered[0] = Components.onTheEventThread(() ->
        {
            for (AutonomyLocomotiveStatus card : autoTabCards(ui))
            {
                List<?> paths = (List<?>) onTheCard(card, "paths");
                JList<?> list = (JList<?>) onTheCard(card, "locAvailPaths");

                if (paths != null && !paths.isEmpty() && list.getModel().getSize() > 0)
                {
                    return new OfferedPaths(list, (Locomotive) onTheCard(card, "locomotive"));
                }
            }

            return null;
        })) != null, 30000);

        if (offered[0] == null) fail("precondition: no train on the Auto tab offers a path");

        return offered[0];
    }

    /** An Auto tab card's list of paths, and its train. */
    private static final class OfferedPaths
    {
        final JList<?> list;
        final Locomotive train;

        OfferedPaths(JList<?> list, Locomotive train)
        {
            this.list = list;
            this.train = train;
        }

        /** A double-click on the first path, as the operator makes it; on the event thread. */
        void doubleClickTheFirst()
        {
            // The Auto tab is not the tab showing, so its list was never laid out: given a size to be clicked at
            list.setSize(400, Math.max(100, list.getPreferredSize().height));

            Rectangle cell = list.getCellBounds(0, 0);

            list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
                cell.x + cell.width / 2, cell.y + cell.height / 2, 2, false, MouseEvent.BUTTON1));
        }
    }

    /** The Auto tab's cards, one for each train. */
    private static List<AutonomyLocomotiveStatus> autoTabCards(TrainControlUI ui)
    {
        return Components.all(MainWindow.control(ui, "autoLocPanel"), AutonomyLocomotiveStatus.class, null);
    }

    private static Object onTheCard(AutonomyLocomotiveStatus card, String name) throws ReflectiveOperationException
    {
        return Reflect.get(AutonomyLocomotiveStatus.class, card, name);
    }

    /**
     * Sets whether an editor is on its way, as Edit Layout does before it posts the editor's build, and asks the one gate
     * - both on the event thread, where the doors ask it.
     */
    private static String askTheGate(TrainControlUI ui, boolean editorAskedFor, boolean start)
    {
        return Components.onTheEventThread(() ->
        {
            MainWindow.set(ui, "editorOnItsWay", editorAskedFor);

            return theGateSays(ui, start);
        });
    }

    /** Why the one gate sends no train now, by Start or by hand, or null; on the event thread. */
    private static String theGateSays(TrainControlUI ui, boolean start)
    {
        return MainWindow.call(ui, "whyNoTrainMayBeSent", start);
    }

    /**
     * The Autonomy tab's other run buttons gray in the turn a run is decided, so a click meanwhile does nothing
     * (MT-1168): Return Home at Start's press, before Start's worker claims, and Start once Execute Timetable claims.
     * Return Home stays grayed while Start's worker waits to claim, a refresh landing meanwhile included, and a Start
     * refused after its press (a diagram refresh came) gives it back.
     *
     * MUTATION: in `startAutonomyActionPerformed`, gray Return Home after the run's thread starts again, or drop the
     * `refreshReturnHomeButton` its refusal posts, the `startPending = false` before it, or `startPending` from
     * `paintReturnHomeFromTheAnswer`, or clear it only on the paths that started nothing; or in `executeTimetableActionPerformed`, gray Start in the timetable thread's
     * posted turn again.
     */
    @Test
    public void testTheOtherRunButtonsGrayWhenARunIsDecided() throws Exception
    {
        final boolean[] seen = new boolean[7];

        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final AbstractButton home = (AbstractButton) MainWindow.control(ui, "returnHomeButton");
            StandingTrain.aTrainAwayFromHome(ui);
            assertTrue(Settle.until(home::isEnabled, 10000), "precondition: Return Home is grayed");
            final AtomicInteger refreshes = MainWindow.part(ui, "refreshesUnderWay");

            try (Answering answering = sayingYesPastTheRoutes(ui))
            {
                Components.run(() ->
                {
                    MainWindow.press(ui, "startAutonomyActionPerformed");
                    refreshes.incrementAndGet();
                });
                assertTrue(Settle.until(MainWindow.control(ui, "startAutonomy")::isEnabled, 10000), "precondition: Start was not"
                    + " refused");
                refreshes.decrementAndGet();
                seen[4] = Settle.until(home::isEnabled, 5000);
                final Object controller = MainWindow.part(ui, "returnHomeController");
                final CountDownLatch released = new CountDownLatch(1);
                holding(ui.getModel().getAutoLayout(), () ->
                {
                    try
                    {
                        Settle.until(() -> waitingAtTheClaim() != null, 10000);
                        Components.run(() -> Reflect.call(controller.getClass(), controller,
                            "refreshReturnHomeButton"));
                        seen[5] = Settle.until(home::isEnabled, 2000);
                    }
                    finally
                    {
                        released.countDown();
                    }
                });
                Components.run(() ->
                {
                    MainWindow.press(ui, "startAutonomyActionPerformed");
                    seen[0] = home.isEnabled();
                    home.doClick(0);
                    seen[1] = ui.getModel().getAutoLayout().isStagingInProgress();
                });
                assertTrue(released.await(30, TimeUnit.SECONDS), "precondition: the hold did not end");
                assertTrue(Settle.until(MainWindow.control(ui, "gracefulStop")::isEnabled, 10000), "precondition: the run did not start");
                seen[6] = Settle.until(() -> !pending(ui), 10000);
                stop(ui);
            }
        });
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final AbstractButton start = (AbstractButton) MainWindow.control(ui, "startAutonomy");
            MainWindow.set(ui, "conditionalRouteWarningShown", true);
            assertTrue(Settle.until(start::isEnabled, 10000), "precondition: Start is grayed");
            Components.run(() ->
            {
                MainWindow.press(ui, "executeTimetableActionPerformed");
                SwingUtilities.invokeLater(() ->
                {
                    seen[2] = ui.getModel().getAutoLayout().isAutoRunning();
                    seen[3] = start.isEnabled();
                });
            });
            Components.drain(1);
        });

        assertTrue(seen[2], "precondition: Execute Timetable did not claim its run in its first turn");
        assertFalse(seen[0] || seen[1], "Return Home was still offered as Start was pressed (lit, started): "
            + Arrays.toString(seen));
        assertFalse(seen[3], "Start was still offered once Execute Timetable had claimed its run");
        assertTrue(seen[4], "Return Home stayed grayed after Start was refused");
        assertFalse(seen[5], "a refresh lit Return Home while Start's worker waited to claim");
        assertTrue(seen[6], "Start still held Return Home gray once its run was under way");
    }

    /**
     * A Graceful Stop pressed as soon as Start offers it is obeyed: the run is claimed before the stop is offered, so
     * the stop counts.
     *
     * MUTATION: in `startAutonomyActionPerformed`, take out the `claimTheRun` and its refusal: `runLocomotives` then
     * claims on the run's thread.
     */
    @Test
    public void testAGracefulStopPressedAsTheRunStartsIsObeyed() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui -> aStopAsItIsOfferedIsObeyed(ui, "startAutonomyActionPerformed"));
    }

    /**
     * The same for Execute Timetable: its run is claimed on the event thread before the stop is offered.
     *
     * MUTATION: in `claimTheRunPastTheGate`, take out the `claimTheRun` and its refusal, and drop the
     * `gracefulStops` comparison in `executeTimetableInternal`: `executeTimetable` then claims on the timetable's thread.
     */
    @Test
    public void testAGracefulStopPressedAsTheTimetableStartsIsObeyed() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui -> aStopAsItIsOfferedIsObeyed(ui, "executeTimetableActionPerformed"));
    }

    /**
     * The same for Return Home: its run is claimed in the gate's turn that offers the stop, after the plan.
     *
     * MUTATION: in `ReturnHomeController.requestReturnToHome`, move the run's claim in `claimTheRunPastTheGate` to just before
     * `executeTimetable`, and drop the `gracefulStops` comparison in `executeTimetableInternal`.
     */
    @Test
    public void testAGracefulStopPressedAsReturnHomeStartsIsObeyed() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            StandingTrain.aTrainAwayFromHome(ui);
            aStopAsItIsOfferedIsObeyed(ui, "returnHomeButtonActionPerformed");
        });
    }

    /**
     * A program's stop asked after Start's thread claims the run, before Graceful Stop is offered, stops that run
     * (OB-615): it was told there was no autonomy to stop, and the run went on.
     *
     * MUTATION: in `requestStopAutonomy`, take a stop only where Graceful Stop is lit.
     */
    @Test
    public void testAProgramsStopAsStartClaimsTheRunIsObeyed() throws Exception
    {
        onAnAnsweredWindow(ui -> aProgramsStopBeforeStartsOfferIsObeyed(ui,
            () -> Components.run(() -> MainWindow.press(ui, "startAutonomyActionPerformed")), false));
    }

    /**
     * The same after a program's own start, `requestStartAutonomy` from its thread.
     *
     * MUTATION: in `requestStopAutonomy`, take a stop only where Graceful Stop is lit.
     */
    @Test
    public void testAProgramsStopJustAfterItsOwnStartIsObeyed() throws Exception
    {
        onAnAnsweredWindow(ui -> aProgramsStopBeforeStartsOfferIsObeyed(ui, ui::requestStartAutonomy, false));
    }

    /**
     * The same for Execute Timetable, asked in the event thread's turn that claims the run and offers the stop.
     *
     * MUTATION: in `requestStopAutonomy`, take a stop only where Graceful Stop is lit.
     */
    @Test
    public void testAProgramsStopAsTheTimetableClaimsTheRunIsObeyed() throws Exception
    {
        onAnAnsweredWindow(ui -> aProgramsStopInTheClaimsTurnIsObeyed(ui, "executeTimetableActionPerformed"));
    }

    /**
     * A stop asked before Start's offer acts while the event thread is still busy, rather than leave the trains running until it is free
     * (OB-615).
     *
     * MUTATION: in `requestStopAutonomy`, press Graceful Stop in an `invokeLater`.
     */
    @Test
    public void testAProgramsStopActsWhileTheEventThreadIsBusy() throws Exception
    {
        onAnAnsweredWindow(ui -> aProgramsStopBeforeStartsOfferIsObeyed(ui, ui::requestStartAutonomy, true));
    }

    /**
     * A stop asked as Return Home claims its run is obeyed (OB-615): it was taken as one during its planning, and then
     * ignored.
     *
     * MUTATION: in `requestStopAutonomy`, press Graceful Stop only where it is lit, and only record any other stop.
     */
    @Test
    public void testAProgramsStopAsReturnHomeClaimsTheRunIsObeyed() throws Exception
    {
        onAnAnsweredWindow(ui -> aProgramsStopInTheClaimsTurnIsObeyed(ui, "returnHomeButtonActionPerformed"));
    }

    /**
     * A stop taken in that gap with trains already out is said to be issued while they finish, as one pressed on the
     * button is (OB-615).
     *
     * MUTATION: in `requestStopAutonomy`, drop `railway != null && railway.isAutoRunning()`.
     */
    @Test
    public void testAStopBeforeStartsOfferIsSaidToBeIssuedWhileItsTrainsFinish() throws Exception
    {
        onAnAnsweredWindow(ui ->
        {
            // Counts one journey as under way, as a train that set off does
            final AtomicInteger journeys = ofTheRailway(ui.getModel().getAutoLayout(), "locomotiveThreads");

            try
            {
                aProgramsStopBeforeStartsOffer(ui, ui::requestStartAutonomy, () ->
                {
                    journeys.incrementAndGet();
                    assertNull(aProgramAsksTheStop(ui), "a stop asked before Start's offer was refused");
                });
                // The stop is counted on a thread of its own
                assertTrue(Settle.until(() -> !pending(ui) && !ui.getModel().getAutoLayout().isAutoRunning(), 10000),
                    "precondition: Start's press or the first stop did not end");
                assertEquals(asks(ui), I18n.t("autolayout.errorStopRequestAlreadyIssuedWaitForTrains"),
                    "a second stop while the trains of the first finish");
            }
            finally
            {
                journeys.decrementAndGet();
            }
        });
    }

    /**
     * A program that starts autonomy and at once asks it to stop starts nothing, hears of no failure, and can start it
     * again (OB-615).  The event thread is held, so Start's worker cannot come to its claim before the stop.  Nor is the
     * stop called already issued while an earlier one's worker has yet to see its trains at rest.
     *
     * MUTATION: in `requestStopAutonomy`, ask `stopUnderWay` where `starting` too, or drop `|| run.isStartPending()`; or in
     * `startAutonomyActionPerformed`, count the stops from 0, and the second start runs nothing.
     */
    @Test
    public void testAProgramsStopRightAfterItsOwnStartStartsNothing() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final int claims = claims(ui);
            final String[] said = new String[1];

            try (Answering answering = sayingYesPastTheRoutes(ui))
            {
                whileTheEventThreadIsHeld(() ->
                {
                    ui.requestStartAutonomy();
                    MainWindow.set(ui, "stopUnderWay", true);
                    said[0] = aProgramAsksTheStop(ui);
                    MainWindow.set(ui, "stopUnderWay", false);
                });
                nothingWasClaimed(ui, claims, said[0]);
                assertTrue(answering.asked().isEmpty(),
                    "a start stopped before it ran was called a failure: " + answering.asked());

                ui.requestStartAutonomy();
                assertTrue(Settle.until(MainWindow.control(ui, "gracefulStop")::isEnabled, 15000)
                    && ui.getModel().getAutoLayout().isAutoRunning(), "the stop of one start stopped the next one too: "
                    + answering.asked());
                stop(ui);
            }
        });
    }

    /**
     * A stop asked as Execute Timetable is pressed, before the turn that asks its questions and claims, starts nothing
     * (OB-615).
     *
     * MUTATION: in `executeTimetableActionPerformed`, call `setStartPending(true)` in the posted turn, or count the
     * Graceful Stops there.
     */
    @Test
    public void testAProgramsStopAsExecuteTimetableIsPressedStartsNothing() throws Exception
    {
        onAnAnsweredWindow(ui ->
        {
            final int claims = claims(ui);
            final String[] said = new String[1];

            Components.run(() ->
            {
                MainWindow.press(ui, "executeTimetableActionPerformed");
                said[0] = aProgramAsksTheStop(ui);
            });
            nothingWasClaimed(ui, claims, said[0]);
        });
    }

    /**
     * A stop asked while Start's question about the enabled routes is open is taken, and Yes then starts nothing
     * (OB-615).
     *
     * MUTATION: in `RunControl.claimTheRun`, drop the `gracefulStops() != gracefulAtPress` refusal.
     */
    @Test
    public void testAStopAtStartsQuestionStartsNothing() throws Exception
    {
        aStopAtTheRoutesQuestionStartsNothing("startAutonomyActionPerformed", false);
    }

    /**
     * The same at Execute Timetable's question (OB-615).
     *
     * MUTATION: in `executeTimetableActionPerformed`, call `setStartPending(false)` before `turn.run()`.
     */
    @Test
    public void testAStopAtExecuteTimetablesQuestionStartsNothing() throws Exception
    {
        aStopAtTheRoutesQuestionStartsNothing("executeTimetableActionPerformed", false);
    }

    /**
     * The same where the setup is loaded again after the stop, before Yes: the railway that would run is not the one
     * the stop was counted on (OB-615).
     *
     * MUTATION: in `gracefulStopsAtThePress`, answer 0 for any other railway.
     */
    @Test
    public void testAStopBeforeAReloadStillStartsNothing() throws Exception
    {
        aStopAtTheRoutesQuestionStartsNothing("startAutonomyActionPerformed", true);
    }

    /**
     * A Graceful Stop of an earlier run does not keep Start from running where the setup is loaded again while Start
     * asks (OB-615).
     *
     * MUTATION: in `gracefulStopsAtThePress`, always answer `then`.
     */
    @Test
    public void testAnEarlierStopDoesNotRefuseAStartOverAReload() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final Layout first = ui.getModel().getAutoLayout();
            final List<String> asked;

            first.runs().stopGracefully();
            asked = pressedWithTheRoutesAsked(ui, "startAutonomyActionPerformed", () -> loadedAgain(ui));
            assertTrue(ui.getModel().getAutoLayout() != first, "precondition: the setup was not loaded again");
            assertTrue(Settle.until(MainWindow.control(ui, "gracefulStop")::isEnabled, 15000)
                && ui.getModel().getAutoLayout().isAutoRunning(), "after an earlier run's Graceful Stop, Start ran nothing"
                + " over a setup loaded again while it asked: " + asked);
            stop(ui);
        });
    }

    /** Asks the stop at `handler`'s routes question, loads the setup again if `reloaded`, answers Yes: nothing runs. */
    private static void aStopAtTheRoutesQuestionStartsNothing(String handler, boolean reloaded) throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final int claims = reloaded ? 0 : claims(ui);
            final String[] said = {"not asked"};
            final List<String> asked = pressedWithTheRoutesAsked(ui, handler, () ->
            {
                said[0] = aProgramAsksTheStop(ui);
                if (reloaded) loadedAgain(ui);
            });

            nothingWasClaimed(ui, claims, said[0]);
            assertEquals(asked, Collections.singletonList(I18n.t("route.ui.confirmConditionalRoutesActiveProceed")),
                "a start stopped at its question said more: " + asked);
        });
    }

    /** Presses `handler`, runs `atTheQuestion` while its routes question is open, answers Yes, and gives all it asked. */
    private static List<String> pressedWithTheRoutesAsked(TrainControlUI ui, String handler, Held atTheQuestion)
        throws Exception
    {
        final String question = I18n.t("route.ui.confirmConditionalRoutesActiveProceed");
        final String armed = "OB-615 armed";

        assertTrue(ui.getModel().newRoute(armed, new ArrayList<>(), 0,
            Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null), "precondition: no route made");
        ((MarklinRoute) ui.getModel().getRoute(armed)).enable();
        MainWindow.set(ui, "conditionalRouteWarningShown", false);
        try (Answering answering = Answering.start(message ->
        {
            try
            {
                if (question.equals(message)) atTheQuestion.run();
            }
            catch (Exception e)
            {
                throw new IllegalStateException(e);
            }
            return Answering.pressAt(0);
        }))
        {
            SwingUtilities.invokeLater(() -> MainWindow.press(ui, handler));
            assertTrue(answering.awaitAsked(1, 20000), "precondition: the routes question was not asked");
            // Until the press is over, given up or running, and with it what it said
            Settle.until(() -> !pending(ui) && (runButtons(ui).get(1) || atRest(ui)), 20000);
            Components.settle();
            return new ArrayList<>(answering.asked());
        }
    }

    /** The running setup built and loaded again, as a program does it. */
    private static void loadedAgain(TrainControlUI ui) throws Exception
    {
        ui.getModel().parseAuto(ui.getAutonomySession().buildConfiguration());
    }

    /**
     * A stop asked as Return Home's run comes to its claim, the plan made and the gate past, is obeyed (OB-615): it was
     * taken as one during the planning, which nothing read any more.
     *
     * MUTATION: in `requestStopAutonomy`, drop the `railway.runs().stopGracefully()`, or the
     * `run.setStopRequested(true)`.
     */
    @Test
    public void testAProgramsStopAsReturnHomesRunComesToItsClaimIsObeyed() throws Exception
    {
        onAnAnsweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();
            final CountDownLatch done = new CountDownLatch(1);
            final boolean[] seen = new boolean[1];
            final String[] said = {"not asked", "not asked"};

            StandingTrain.aTrainAwayFromHome(ui);
            final int claims = claims(ui);

            // The plan waits for the railway's monitor, so the stop lock is taken after the press's claim to plan and
            // before the run's
            synchronized (railway)
            {
                Components.run(() -> MainWindow.press(ui, "returnHomeButtonActionPerformed"));
                holding(railway, () ->
                {
                    seen[0] = Settle.until(() -> threadsAtTheClaim() == 1, 30000);
                    said[0] = asks(ui);
                    said[1] = asks(ui);
                    done.countDown();
                });
            }

            assertTrue(done.await(60, TimeUnit.SECONDS) && seen[0], "precondition: Return Home's run"
                + " did not come to its claim");
            nothingWasClaimed(ui, claims, said[0]);
            assertEquals(said[1], I18n.t("autolayout.errorStopRequestAlreadyIssuedWaitForTrains"), "a second stop while"
                + " Return Home ends on the first");
        });
    }

    /**
     * Two Starts at the claim at once: the one refused does not lose the stop a program asks of the other's run
     * (OB-615).  The event thread is held, so that run does not offer Graceful Stop yet.
     *
     * MUTATION: take the stop only where the button is lit or a door is pending, and make
     * `AutonomyRun.setStartPending` a plain write.
     */
    @Test
    public void testAProgramsStopAfterTheLosingStartIsObeyed() throws Exception
    {
        onAnAnsweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();
            final int before = railway.runs().gracefulStops();
            final boolean[] both = new boolean[1];
            final String[] said = {"not asked"};
            final CountDownLatch atTheClaim = new CountDownLatch(1);
            final CountDownLatch goOn = new CountDownLatch(1);
            final CountDownLatch claimed = new CountDownLatch(1);
            final CountDownLatch let = new CountDownLatch(1);

            takeUpTheGap(() ->
            {
                claimed.countDown();
                Settle.until(() -> let.getCount() == 0, 30000);
            });
            try
            {
                holding(railway, () ->
                {
                    both[0] = Settle.until(() -> threadsAtTheClaim() == 2, 30000);
                    atTheClaim.countDown();
                    goOn.await(10, TimeUnit.SECONDS);
                });
                for (int i = 0; i < 2; i++) new Thread(() -> MainWindow.press(ui, "startAutonomyActionPerformed"), "program " + i).start();
                assertTrue(atTheClaim.await(60, TimeUnit.SECONDS) && both[0],
                    "precondition: two Starts did not come to the claim together");

                whileTheEventThreadIsHeld(() ->
                {
                    goOn.countDown();
                    assertTrue(claimed.await(10, TimeUnit.SECONDS)
                        && Settle.until(() -> Settle.noThreadIn("startAutonomyActionPerformed"), 10000),
                        "precondition: one Start did not claim with the other refused");
                    said[0] = aProgramAsksTheStop(ui);
                });
            }
            finally
            {
                takeUpTheGap(null);
                let.countDown();
            }
            theRunDoesNotGoOn(ui, railway, before, said[0]);
        });
    }

    /**
     * A stop asked of a run that offers Graceful Stop, as another door waits to be refused at the claim, is obeyed: the
     * refusal does not undo it (OB-615).
     *
     * MUTATION: in `requestStopAutonomy`, record the stop without pressing Graceful Stop while a door is pending.
     */
    @Test
    public void testAProgramsStopAsAnotherDoorIsRefusedIsObeyed() throws Exception
    {
        onAnAnsweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();
            final int before = railway.runs().gracefulStops();
            final CountDownLatch done = new CountDownLatch(1);
            final boolean[] seen = new boolean[2];
            final String[] said = {"not asked"};

            holding(railway, () ->
            {
                seen[0] = Settle.until(() -> threadsAtTheClaim() == 1, 10000);
                seen[1] = railway.runs().claimTheRun(false) != 0;
                MainWindow.control(ui, "gracefulStop").setEnabled(true);
                said[0] = asks(ui);
                done.countDown();
            });
            SwingUtilities.invokeLater(() -> MainWindow.press(ui, "executeTimetableActionPerformed"));
            assertTrue(done.await(30, TimeUnit.SECONDS) && seen[0] && seen[1], "precondition: no door"
                + " waited at the claim, or the other run could not claim: " + Arrays.toString(seen));
            theRunDoesNotGoOn(ui, railway, before, said[0]);
        });
    }

    /**
     * Another door pressed and refused, before the stop or after it, does not cost Start's pending run its stop
     * (OB-615).  Each press of Execute Timetable, whose list is empty, lowers the window's own mark of a stop.
     *
     * MUTATION: make `AutonomyRun.setStartPending` a plain write; or refuse Start's claim on `stopRequested()` in place
     * of the count.
     */
    @Test
    public void testAnotherDoorsRefusalLeavesStartsStopStanding() throws Exception
    {
        onAnAnsweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();
            final int claims = claims(ui);
            final CountDownLatch done = new CountDownLatch(1);
            final boolean[] seen = new boolean[4];
            final String[] said = {"not asked"};

            railway.setTimetable(new ArrayList<>());
            holding(railway, () ->
            {
                try
                {
                    seen[0] = Settle.until(() -> threadsAtTheClaim() == 1, 30000);
                    seen[1] = executeTimetableIsRefused(ui);
                    said[0] = asks(ui);
                    seen[2] = executeTimetableIsRefused(ui);
                    seen[3] = !Reflect.run(ui).stopRequested();
                }
                finally
                {
                    done.countDown();
                }
            });
            Components.run(() -> MainWindow.press(ui, "startAutonomyActionPerformed"));
            assertTrue(done.await(60, TimeUnit.SECONDS), "precondition: the presses did not end");
            assertEquals(Arrays.toString(seen), "[true, true, true, true]", "precondition: Start did not wait at its claim,"
                + " or a press of Execute Timetable was not refused and did not lower the mark");
            nothingWasClaimed(ui, claims, said[0]);
        });
    }

    /** Presses Execute Timetable over an empty list, waits for its refusal, and gives whether the button came back. */
    private static boolean executeTimetableIsRefused(TrainControlUI ui) throws Exception
    {
        Components.run(() -> MainWindow.press(ui, "executeTimetableActionPerformed"));
        final boolean back = Settle.until(() -> runButtons(ui).get(2), 10000);

        Components.drain(1);
        return back;
    }

    /**
     * A run stopped between its claim and its offer, by a program's request or on the railway itself, is not offered
     * Graceful Stop (OB-615).  The request's own thread waits at the stop lock meanwhile, so its run still counts as on.
     *
     * MUTATION: in `offerGracefulStop`, drop either half of the condition.
     */
    @Test
    public void testNoGracefulStopIsOfferedOverARunStoppedSinceItsClaim() throws Exception
    {
        for (boolean requested : new boolean[] {true, false}) onAnAnsweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();
            final CountDownLatch let = new CountDownLatch(1);
            final List<Object> seen = Collections.synchronizedList(new ArrayList<>());

            MainWindow.control(ui, "startAutonomy").addPropertyChangeListener("enabled", e ->
            {
                if (!seen.isEmpty() || !Boolean.FALSE.equals(e.getNewValue())) return;
                try
                {
                    if (requested) holding(railway, () -> let.await(30, TimeUnit.SECONDS));
                    seen.add(railway.isAutoRunning() ? "claimed" : "not claimed");
                    if (!requested) railway.stopLocomotives();
                    else if (aProgramAsksTheStop(ui) != null) seen.add("refused");
                }
                catch (Exception failed)
                {
                    seen.add(failed);
                }
            });
            MainWindow.control(ui, "gracefulStop").addPropertyChangeListener("enabled", e ->
            {
                if (!seen.isEmpty() && Boolean.TRUE.equals(e.getNewValue())) seen.add("Graceful Stop offered");
            });

            try
            {
                Components.run(() -> MainWindow.press(ui, "executeTimetableActionPerformed"));
                Components.drain(1);
            }
            finally
            {
                let.countDown();
            }
            assertEquals(seen, Collections.singletonList("claimed"), "a run stopped since its claim (by a request: "
                + requested + ")");
        });
    }

    /**
     * A stop is taken from the moment Return Home claims the railway to plan, before the window marks its flow
     * (OB-615).
     *
     * MUTATION: in `requestStopAutonomy`, ask `run.isStaging()` for `railway.isStagingInProgress()`.
     */
    @Test
    public void testAStopAsReturnHomeClaimsToPlanIsTaken() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final RunControl runs = ui.getModel().getAutoLayout().runs();
            final int before = runs.gracefulStops();

            assertEquals(runs.claimTheRun(true), -1, "precondition: the railway could not be claimed to plan");
            try
            {
                assertNull(aProgramAsksTheStop(ui), "a stop asked as Return Home claimed the railway was refused");
                assertEquals(runs.gracefulStops(), before + 1, "the stop taken was not counted, so Return Home would run");
            }
            finally
            {
                ui.getModel().getAutoLayout().setStagingInProgress(false);
            }
        });
    }

    /** The loaded railway's number of run claims made and taken up. */
    private static int claims(TrainControlUI ui)
    {
        return ofTheRailway(ui.getModel().getAutoLayout(), "claims");
    }

    /** A counter or a lock the railway keeps to itself. */
    @SuppressWarnings("unchecked")
    private static <T> T ofTheRailway(Layout railway, String name)
    {
        return (T) Reflect.get(Layout.class, railway, name);
    }

    /** How many threads wait for the stop lock at the railway's claim. */
    private static long threadsAtTheClaim()
    {
        return Thread.getAllStackTraces().entrySet().stream().filter(thread -> thread.getKey().getState()
            == Thread.State.BLOCKED && thread.getValue().length > 0
            && "claimTheRun".equals(thread.getValue()[0].getMethodName())).count();
    }

    /** Runs `meanwhile` with the event thread held. */
    private static void whileTheEventThreadIsHeld(Held meanwhile) throws Exception
    {
        final CountDownLatch held = new CountDownLatch(1);
        final CountDownLatch let = new CountDownLatch(1);

        SwingUtilities.invokeLater(() ->
        {
            held.countDown();
            Settle.until(() -> let.getCount() == 0, 60000);
        });
        try
        {
            assertTrue(held.await(10, TimeUnit.SECONDS), "precondition: the event thread was not held");
            meanwhile.run();
        }
        finally
        {
            let.countDown();
        }
    }

    /** What `requestStopAutonomy` answers on this thread: its refusal, or null once taken. */
    private static String asks(TrainControlUI ui)
    {
        try
        {
            ui.requestStopAutonomy();
            return null;
        }
        catch (Exception refused)
        {
            return String.valueOf(refused.getMessage());
        }
    }

    /** The door stopped before its claim is done: no run was claimed since `claims`, and the buttons stand at rest. */
    private static void nothingWasClaimed(TrainControlUI ui, int claims, String said)
    {
        final boolean rests = Settle.until(() -> atRest(ui), 20000);

        assertEquals(claims(ui), claims, "a run was claimed after a program asked it to stop; the program was told: " + said);
        assertNull(said, "a stop that was obeyed was refused");
        assertTrue(rests, "the run buttons did not come back after a start that was stopped (Start, Graceful Stop, Execute"
            + " Timetable): " + runButtons(ui));
    }

    /** Whether no door is pending or planning, no run is on, no message is up, and the run buttons stand as at rest. */
    private static boolean atRest(TrainControlUI ui)
    {
        return !pending(ui) && !ui.isAutonomyBusy() && runButtons(ui).equals(Arrays.asList(true, false, true))
            && Arrays.stream(Window.getWindows()).noneMatch(w -> w instanceof JDialog && w.isShowing());
    }

    /** Whether a run door was pressed that has not claimed or given up. */
    private static boolean pending(TrainControlUI ui)
    {
        try
        {
            return (Boolean) Reflect.getRun(ui, "startPending");
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /** Whether Start, Graceful Stop and Execute Timetable are enabled. */
    private static List<Boolean> runButtons(TrainControlUI ui)
    {
        return Arrays.asList(MainWindow.control(ui, "startAutonomy").isEnabled(),
            MainWindow.control(ui, "gracefulStop").isEnabled(), MainWindow.control(ui, "executeTimetable").isEnabled());
    }

    /**
     * Starts by `start` and has a program ask for the stop before Start's offer; the run must not go on.  With
     * `whileBusy` it must stop before the event thread is let go.
     */
    private static void aProgramsStopBeforeStartsOfferIsObeyed(TrainControlUI ui, Held start, boolean whileBusy)
        throws Exception
    {
        final Layout railway = ui.getModel().getAutoLayout();
        final int before = railway.runs().gracefulStops();
        final String[] said = new String[1];

        aProgramsStopBeforeStartsOffer(ui, start, () ->
        {
            said[0] = aProgramAsksTheStop(ui);
            assertTrue(!whileBusy || Settle.until(() -> !railway.isAutoRunning(), 5000), "the run went on while the event"
                + " thread was busy, after a program asked it to stop; the program was told: " + said[0]);
        });
        theRunDoesNotGoOn(ui, railway, before, said[0]);
    }

    /**
     * Starts by `start` and runs `inTheGap` once Start's thread has claimed the run.  The stop lock holds the claim until
     * the event thread is held, so the offer of Graceful Stop waits behind that hold, and the run is held before it takes
     * up its claim, so no train holds the railway's monitor meanwhile.
     */
    private static void aProgramsStopBeforeStartsOffer(TrainControlUI ui, Held start, Held inTheGap) throws Exception
    {
        final Layout railway = ui.getModel().getAutoLayout();
        final CountDownLatch held = new CountDownLatch(1);
        final CountDownLatch let = new CountDownLatch(1);
        final CountDownLatch claimed = new CountDownLatch(1);
        final boolean[] seen = new boolean[2];
        final Runnable waitForLet = () ->
        {
            Settle.await(let, 30, TimeUnit.SECONDS);
        };

        takeUpTheGap(waitForLet);
        try
        {
            holding(railway, () ->
            {
                try
                {
                    seen[0] = Settle.until(() -> waitingAtTheClaim() != null, 30000)
                        && !waitingAtTheClaim().getName().startsWith("AWT-EventQueue");
                    if (!seen[0]) return;
                    SwingUtilities.invokeLater(() ->
                    {
                        held.countDown();
                        waitForLet.run();
                    });
                    seen[1] = held.await(10, TimeUnit.SECONDS);
                }
                finally
                {
                    claimed.countDown();
                }
            });
            start.run();

            assertTrue(claimed.await(60, TimeUnit.SECONDS) && seen[0] && seen[1],
                "precondition: Start's thread did not come to claim the run with the event thread held");
            assertTrue(Settle.until(railway::isAutoRunning, 10000),
                "precondition: Start's thread did not claim the run");
            assertFalse(MainWindow.control(ui, "gracefulStop").isEnabled(), "precondition: Graceful Stop was offered already");
            inTheGap.run();
        }
        finally
        {
            takeUpTheGap(null);
            let.countDown();
        }
    }

    /**
     * Presses `handler`, whose claim and offer share one turn of the event thread, and has a program ask for the stop
     * in that turn: where the claim grays Start, before Graceful Stop is offered.  Return Home is given a train away
     * from home to send.
     */
    private static void aProgramsStopInTheClaimsTurnIsObeyed(TrainControlUI ui, String handler) throws Exception
    {
        final Layout railway = ui.getModel().getAutoLayout();
        final int before = railway.runs().gracefulStops();
        final JComponent start = MainWindow.control(ui, "startAutonomy");
        final JComponent graceful = MainWindow.control(ui, "gracefulStop");
        final AtomicReference<String> said =
            new AtomicReference<>("-");
        final PropertyChangeListener inTheGap = e ->
        {
            if ("-".equals(said.get()) && Boolean.FALSE.equals(e.getNewValue()) && railway.isAutoRunning()
                && !graceful.isEnabled())
            {
                said.set(aProgramAsksTheStop(ui));
            }
        };

        if (handler.startsWith("returnHome")) StandingTrain.aTrainAwayFromHome(ui);
        assertTrue(start.isEnabled(), "precondition: Start is grayed, so the claim cannot be found by its graying");
        start.addPropertyChangeListener("enabled", inTheGap);
        try
        {
            Components.run(() -> MainWindow.press(ui, handler));
            assertTrue(Settle.until(() -> !"-".equals(said.get()), 60000), "precondition: the run was not claimed");
        }
        finally
        {
            start.removePropertyChangeListener("enabled", inTheGap);
        }

        theRunDoesNotGoOn(ui, railway, before, said.get());
    }

    /** A program's stop request from its own thread, holding the railway's monitor: its refusal, or null once taken. */
    private static String aProgramAsksTheStop(TrainControlUI ui)
    {
        final Layout railway = ui.getModel().getAutoLayout();
        final AtomicReference<String> said = new AtomicReference<>("the request held the railway's monitor for 5"
            + " seconds without returning");
        final Thread program = new Thread(() ->
        {
            synchronized (railway)
            {
                try
                {
                    ui.requestStopAutonomy();
                    said.set(null);
                }
                catch (Exception e)
                {
                    said.set(String.valueOf(e.getMessage()));
                }
            }
        }, "a program");

        program.setDaemon(true);
        program.start();
        try
        {
            program.join(5000);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }

        return said.get();
    }

    /** The stop a program asked was obeyed as a Graceful Stop: the run claimed before it ends, and the buttons come back. */
    private static void theRunDoesNotGoOn(TrainControlUI ui, Layout railway, int before,
        String said)
    {
        assertTrue(Settle.until(() -> railway.runs().gracefulStops() != before && !railway.isAutoRunning(), 10000),
            "the run goes on after a program asked it to stop between its claim and the offer of Graceful Stop; the"
            + " program was told: " + said);
        assertNull(said, "a program's stop asked between the run's claim and the offer of Graceful Stop was refused");
        assertTrue(Settle.until(() -> atRest(ui), 60000), "the run buttons did not come back after the stop (Start,"
            + " Graceful Stop, Execute Timetable): " + runButtons(ui));
    }

    /**
     * A Graceful Stop pressed as Start's run starts, before the run takes up its claim, is not called a failure: the
     * run ends without "No train could be started", which is for a run with no startable train.  The run's take-up is
     * held until the stop has acted.
     *
     * MUTATION: in `startAutonomyActionPerformed`'s run thread, take out `&& !this.gracefulStopRequested`.
     */
    @Test
    public void testAStopBeforeTheTrainsSetOffIsNotCalledAFailure() throws Exception
    {
        final CountDownLatch stopped = new CountDownLatch(1);
        final String nothing = I18n.t("autolayout.ui.errorNothingStarted");

        SandboxedWindow.onAPoweredWindow(ui ->
        {
            takeUpTheGap(() ->
            {
                Settle.await(stopped, 10, TimeUnit.SECONDS);
            });

            try (Answering answering = sayingYesPastTheRoutes(ui))
            {
                Components.run(() -> MainWindow.press(ui, "startAutonomyActionPerformed"));
                assertTrue(Settle.until(MainWindow.control(ui, "gracefulStop")::isEnabled, 10000), "precondition: no Graceful Stop"
                    + " offered");
                stop(ui);
                stopped.countDown();
                assertTrue(Settle.until(() -> Settle.noThreadIn("startAutonomyActionPerformed"), 10000),
                    "precondition: Start's run did not end");
                Settle.until(() -> answering.asked().contains(nothing), 2000);

                assertFalse(answering.asked().contains(nothing), "a Graceful Stop pressed as the run started was"
                    + " called a failure: " + answering.asked());
            }
            finally
            {
                takeUpTheGap(null);
                stopped.countDown();
            }
        });
    }

    /**
     * A stop between Start's claim and its run taking it up leaves no claim to take (OB-576).  Start's run, held there,
     * starts nothing after the stop alone; after the stop and another door's claim it runs no train and leaves that
     * claim standing for the door's own run.
     *
     * MUTATION: in `RunControl.takeTheClaim`, take out `&& claim == owner.claims`.
     */
    @Test
    public void testAStopInStartsGapLeavesItsRunNothingToTakeUp() throws Exception
    {
        onAnAnsweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();
            final boolean[] claimed = new boolean[1];
            final AtomicInteger out = ofTheRailway(railway, "locomotiveThreads");

            inStartsGap(ui, railway.runs()::stopGracefully);
            assertFalse(railway.isRunning(), "Start's run started after a stop made before it took up its claim");

            inStartsGap(ui, () ->
            {
                railway.runs().stopGracefully();
                claimed[0] = railway.runs().claimTheRun(false) != 0;
            });
            assertTrue(claimed[0], "precondition: another door could not claim the railway after the stop");
            // A train's thread counts itself once it runs, so one the run set off is given the time to show
            Settle.until(() -> out.get() > 0, 3000);
            assertEquals(out.get(), 0, "Start's stopped run took up the claim another door made after the stop");
            assertTrue(railway.isRunning(), "the other door's claim no longer stands");
        });
    }

    /**
     * A program's runLocomotives() after a stop in that gap starts its own run at once, rather than taking up Start's
     * stopped claim and leaving Start's run to claim afresh (OB-576).
     *
     * MUTATION: in `RunControl.takeTheClaim`, take out `claim == 0 ? this.claimTheRun(false) != 0 : `.
     */
    @Test
    public void testAProgramsRunAfterAStopInStartsGapIsItsOwn() throws Exception
    {
        onAnAnsweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();
            final boolean[] ran = new boolean[1];

            inStartsGap(ui, () ->
            {
                railway.runs().stopGracefully();
                railway.runLocomotives();
                ran[0] = railway.isAutoRunning();
            });
            assertTrue(ran[0], "a program's run after the stop took up Start's stopped claim and started nothing");
        });
    }

    /**
     * Execute Timetable's run takes up only its own claim (OB-576): after a stop and another door's claim between its
     * claim and its run, it runs no timetable over the run that holds the railway.
     *
     * MUTATION: in `Layout.executeTimetable(int, int, int)`, take up `this.claims` for any non-zero claim.
     */
    @Test
    public void testExecuteTimetableTakesUpOnlyItsOwnClaim() throws Exception
    {
        onAnAnsweredWindow(ui -> assertEquals(aClaimTakenOverInTheTimetablesGap(ui), 0,
            "Execute Timetable's stopped run took up the claim another door made after the stop"));
    }

    /**
     * Its thread then gives back only what it still owns, not Start or Graceful Stop, which stay with the run that
     * took over (OB-576).
     *
     * MUTATION: in `executeTimetableActionPerformed`, give back Start and Graceful Stop even where the run was not its
     * own.
     */
    @Test
    public void testExecuteTimetableLeavesARunThatTookOverItsButtons() throws Exception
    {
        onAnAnsweredWindow(ui ->
        {
            aClaimTakenOverInTheTimetablesGap(ui);
            assertTrue(MainWindow.control(ui, "gracefulStop").isEnabled(),
                "Graceful Stop was grayed under the run that took over");
        });
    }

    /**
     * Presses Execute Timetable with a stop and another door's claim between its claim and its run; waits until its
     * thread ends or a timetable entry starts, and gives the entries running then.
     */
    private static int aClaimTakenOverInTheTimetablesGap(TrainControlUI ui) throws Exception
    {
        final Layout railway = ui.getModel().getAutoLayout();
        final AtomicInteger entries = ofTheRailway(railway, "timetableEntries");
        final AtomicInteger claimed = new AtomicInteger(-1);

        MainWindow.set(null, "beforeATimetableRuns", (Runnable) () ->
        {
            railway.stopLocomotives();
            claimed.set(railway.runs().claimTheRun(false));
        });

        try
        {
            Components.run(() -> MainWindow.press(ui, "executeTimetableActionPerformed"));
            // The hook first: a thread just started can show no frames yet
            Settle.until(() -> claimed.get() != -1
                && (entries.get() > 0 || Settle.noThreadIn("executeTimetableActionPerformed")), 10000);
        }
        finally
        {
            MainWindow.set(null, "beforeATimetableRuns", null);
        }

        assertTrue(claimed.get() > 0, "precondition: another door could not claim the railway after the stop");
        Components.drain(1);
        return entries.get();
    }

    /** Runs `claim` on a powered window that answers every dialog meanwhile. */
    static void onAnAnsweredWindow(SandboxedWindow.OnTheWindow claim) throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            try (Answering answering = sayingYesPastTheRoutes(ui))
            {
                claim.run(ui);
            }
        });
    }

    /** Presses Start, runs `inTheGap` while its run is held before taking up its claim, then waits for that run. */
    private static void takeUpTheGap(Runnable hook)
    {
        MainWindow.set(null, "beforeStartsRunTakesItsClaim", hook);
    }

    private static void inStartsGap(TrainControlUI ui, Held inTheGap) throws Exception
    {
        final AtomicBoolean held = new AtomicBoolean();
        final AtomicBoolean go = new AtomicBoolean();

        takeUpTheGap(() ->
        {
            held.set(true);
            Settle.until(go::get, 10000);
        });

        try
        {
            Components.run(() -> MainWindow.press(ui, "startAutonomyActionPerformed"));
            assertTrue(Settle.until(held::get, 10000), "precondition: Start's run did not come to take up its claim");
            inTheGap.run();
        }
        finally
        {
            takeUpTheGap(null);
            go.set(true);
        }

        assertTrue(Settle.until(() -> Settle.noThreadIn("startAutonomyActionPerformed"), 10000),
            "precondition: Start's run did not end");
        Components.drain(1);
    }

    /**
     * Presses `handler`, then Graceful Stop as soon as it is offered.  The railway's stop lock is taken as the press
     * ends and held until a claim or a take-up waits for it; a stop offered by then is pressed under the hold, which
     * widens the window between the offer and a late claim and does not create it.  The run must not go on.
     */
    private static void aStopAsItIsOfferedIsObeyed(TrainControlUI ui, String handler) throws Exception
    {
        final Layout railway = ui.getModel().getAutoLayout();
        final CountDownLatch released = new CountDownLatch(1);
        final boolean[] seen = new boolean[2];

        answeringYes(() ->
        {
            MainWindow.press(ui, handler);

            try
            {
                holding(railway, () ->
                {
                    try
                    {
                        seen[0] = Settle.until(() -> waitingAtTheClaim() != null, 30000);

                        // Not where the event thread waits: it would never run the flush
                        if (seen[0] && !waitingAtTheClaim().getName().startsWith("AWT-EventQueue"))
                        {
                            Components.drain(1);
                            seen[1] = MainWindow.control(ui, "gracefulStop").isEnabled();
                            if (seen[1]) stop(ui);
                        }
                    }
                    finally
                    {
                        released.countDown();
                    }
                });
            }
            catch (Exception e)
            {
                throw new IllegalStateException(e);
            }
        });

        assertTrue(released.await(60, TimeUnit.SECONDS) && seen[0], "precondition: no claim came to"
            + " wait for the stop lock");

        if (!seen[1])
        {
            assertTrue(Settle.until(MainWindow.control(ui, "gracefulStop")::isEnabled, 10000), "precondition: no Graceful Stop"
                + " offered");
            stop(ui);
        }

        // Trains already under way may coast on to their next station; the run itself must not go on
        Settle.until(railway::isAutoRunning, 3000);
        assertFalse(railway.isAutoRunning(), "the run goes on after the operator pressed Graceful Stop as it was offered");
    }

    /** Presses Graceful Stop, then waits until its own thread has stopped the railway, by the railway's count of stops. */
    private static void stop(TrainControlUI ui) throws Exception
    {
        final RunControl runs = ui.getModel().getAutoLayout().runs();
        final int before = runs.gracefulStops();

        Components.run(() -> MainWindow.press(ui, "gracefulStopActionPerformed"));
        // Not by its frames: a thread just started can show none
        assertTrue(Settle.until(() -> runs.gracefulStops() != before, 5000), "precondition: the stop's thread did not act");
    }

    /** A thread waiting for the railway's stop lock at a claim or a take-up, or null. */
    private static Thread waitingAtTheClaim()
    {
        for (Map.Entry<Thread, StackTraceElement[]> thread : Thread.getAllStackTraces().entrySet())
        {
            final StackTraceElement[] trace = thread.getValue();

            if (thread.getKey().getState() == Thread.State.BLOCKED && trace.length > 0
                && Arrays.asList("claimTheRun", "takeTheClaim").contains(trace[0].getMethodName())) return thread.getKey();
        }

        return null;
    }

    /**
     * Return Home is refused where another door claims the railway after its busy check, at the press itself, before any
     * plan is made: the check and the claim are one step, in the railway.
     *
     * MUTATION: in `ReturnHomeController.requestReturnToHome`, ignore what `claimTheRun` answers at the press.
     */
    @Test
    public void testReturnHomeIsRefusedWhereAnotherDoorClaimedTheRailwayFirst() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui -> refusedAsAnotherDoorClaims(ui, "returnHomeButtonActionPerformed",
            I18n.f("autolayout.ui.errorReturnHomeTrainsMoving", I18n.t("ui.main.gracefulStop")), true));
    }

    /**
     * Execute Timetable is refused where another door claims the railway after its busy check, and leaves the run
     * buttons as they were: no Graceful Stop is offered over a run it did not start (FR-331).
     *
     * MUTATION: in `TrainControlUI.claimTheRunPastTheGate`, drop the `return 0;` after the railway's refusal, or ignore
     * what `claimTheRun` answers.
     */
    @Test
    public void testExecuteTimetableRefusedByTheRailwayOffersNoGracefulStop() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            refusedAsAnotherDoorClaims(ui, "executeTimetableActionPerformed",
                I18n.t("autolayout.ui.errorWaitForActiveLocomotivesToStop"), false);
            Components.drain(1);
            assertFalse(MainWindow.control(ui, "gracefulStop").isEnabled(), "Execute Timetable refused by the railway offered"
                + " Graceful Stop");
        });
    }

    /**
     * A stop asked after a press was refused, where another door claimed the railway first, ends that door's run, though
     * no Graceful Stop is offered for it; asked again at rest there is nothing to stop, as the refused press left
     * nothing pending (OB-615).
     *
     * MUTATION: in `requestStopAutonomy`, drop `railway != null && railway.isAutoRunning()`; or drop the
     * `setStartPending(false)` of either door; or in `startAutonomyActionPerformed`, ignore what `claimTheRun` answers.
     */
    @Test
    public void testAProgramsStopAfterARefusedPressEndsTheOtherRun() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final String nothing = I18n.t("autolayout.ui.errorNoAutonomyToStop");

            for (String[] door : new String[][] {
                {"startAutonomyActionPerformed", "autolayout.ui.infoWaitForActiveLocomotivesToStop"},
                {"executeTimetableActionPerformed", "autolayout.ui.errorWaitForActiveLocomotivesToStop"}})
            {
                refusedAsAnotherDoorClaims(ui, door[0], I18n.t(door[1]), false);
                assertNull(aProgramAsksTheStop(ui), "a stop of the run that refused " + door[0] + " was refused");
                assertTrue(Settle.until(() -> !ui.isAutonomyBusy(), 10000), "the run that refused " + door[0]
                    + " goes on after the stop");
                assertTrue(Settle.until(() -> nothing.equals(asks(ui)), 10000), "a stop asked at rest after a refused "
                    + door[0] + " was not told there is nothing to stop");
            }
        });
    }

    /**
     * A program's stop ends a run it started on the railway itself, which offers no Graceful Stop (OB-615).
     *
     * MUTATION: in `requestStopAutonomy`, drop `railway != null && railway.isAutoRunning()`.
     */
    @Test
    public void testAProgramsStopEndsARunItStartedOnTheRailway() throws Exception
    {
        onAnAnsweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();
            final int before = railway.runs().gracefulStops();

            railway.runLocomotives();
            assertTrue(railway.isAutoRunning() && !runButtons(ui).get(1), "precondition: the program's run did not start, or"
                + " offers Graceful Stop");
            theRunDoesNotGoOn(ui, railway, before, asks(ui));
        });
    }

    /**
     * Presses `handler` with the railway's stop lock held; once the press waits for it in `claimTheRun`, past its busy
     * check, another door claims the railway there.  The press must start no train and say `why`; `atThePress`, while
     * the press still holds the event thread, where a worker's word could only come after it.
     */
    private static void refusedAsAnotherDoorClaims(TrainControlUI ui, String handler, String why, boolean atThePress)
        throws Exception
    {
        final Layout railway = ui.getModel().getAutoLayout();
        final boolean[] claimed = new boolean[3];
        final List<String> asked;

        try (Answering answering = sayingYesPastTheRoutes(ui))
        {
            holding(railway, () ->
            {
                claimed[0] = Settle.until(() -> waitingAtTheClaim() != null, 5000);
                claimed[1] = railway.runs().claimTheRun(false) != 0;
            });

            SwingUtilities.invokeLater(() ->
            {
                MainWindow.press(ui, handler);

                claimed[2] = answering.asked().contains(why);
            });

            Settle.until(() -> answering.asked().contains(why), 10000);

            Components.drain(1);

            asked = answering.asked();
        }

        assertTrue(claimed[0] && claimed[1], "precondition: the press was not caught between its check and its claim,"
            + " or the other door could not claim: " + Arrays.toString(claimed));

        assertTrue(claimed[2] || !atThePress, "the refusal was not said at the press: " + asked);

        final AtomicInteger running = ofTheRailway(railway, "locomotiveThreads");

        assertEquals(running.get(), 0, "the press ran trains over a railway another door had claimed");

        assertTrue(asked.contains(why), "the press was refused without saying why: " + asked);
    }

    /** What a thread does while it holds a lock. */
    private interface Held
    {
        void run() throws Exception;
    }

    /** Runs `whileHeld` on a daemon thread holding the railway's stop lock, once it holds it. */
    private static void holding(Layout railway, Held whileHeld) throws Exception
    {
        final Object lock = ofTheRailway(railway, "stopLock");
        final CountDownLatch held = new CountDownLatch(1);
        final Thread holder = new Thread(() ->
        {
            synchronized (lock)
            {
                held.countDown();

                try
                {
                    whileHeld.run();
                }
                catch (Exception e)
                {
                    throw new IllegalStateException(e);
                }
            }
        }, "holds the stop lock");

        holder.setDaemon(true);
        holder.start();
        assertTrue(held.await(5, TimeUnit.SECONDS), "precondition: the stop lock was not taken");
    }

    /** Holds the event thread for a while, as a slow refresh does, so what is queued behind it runs in one go. */
    private static void holdTheEventThread(final long millis)
    {
        SwingUtilities.invokeLater(() ->
        {
            try
            {
                Thread.sleep(millis);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        });
    }

    /**
     * A train's length is not changed while trains run (Adam, MT-141: *"Never allow any modifications to a running
     * layout.  This includes locomotive database"*).  Refused at OK, which every length door ends in; at rest it
     * writes.
     *
     * MUTATION: let `applyTrainLength` through while trains run, and this fails.
     */
    @Test
    public void testATrainsLengthIsNotChangedWhileTrainsRun() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();

            final Locomotive loc = ui.getModel().getLocByName(ui.getModel().getLocList().get(0));

            final Integer was = loc.getTrainLength();

            final int other = was == null || was != 7 ? 7 : 8;

            try (Answering answering = sayingYes())
            {
                final String refused = I18n.t("autolayout.ui.errorCannotEditLocomotivesWhileRunning");

                // TRAINS RUNNING, as Return Home's planning makes the railway busy
                railway.setStagingInProgress(true);

                try
                {
                    // AT OK: the dialog's answer, for a dialog opened at rest
                    Components.run(() -> ui.applyTrainLength(loc, other));

                    assertEquals(loc.getTrainLength(), was, "a train's length was written while trains ran (RSA-A1): asked "
                        + answering.asked());

                    assertTrue(answering.asked().contains(refused),
                        "the length was refused without saying why: asked " + answering.asked());
                }
                finally
                {
                    railway.setStagingInProgress(false);
                }

                // THE CONTROL: at rest the same door writes
                Components.run(() -> ui.applyTrainLength(loc, other));

                assertEquals(loc.getTrainLength(), Integer.valueOf(other), "precondition: the door writes nothing even at"
                    + " rest, so this claim cannot tell a refusal from a broken door");
            }

            finally
            {
                loc.setTrainLength(was);
            }
        });
    }

    /**
     * The Auto tab sends no train while Return Home owns the railway.  A second hand send while another runs stays
     * allowed from the Auto tab (Adam, OB-164: *"The user can rely on full autonomy or the panels to send trains more
     * clearly."*).
     *
     * MUTATION: let the Auto tab's double-click ask only whether autonomy is running, and this fails.
     */
    @Test
    public void testTheAutoTabSendsNothingWhileReturnHomeOwnsTheRailway() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();

            try (Answering answering = sayingYes())
            {
                final OfferedPaths offered = anAutoTabListOfPaths(ui);
                final Locomotive sent = offered.train;

                // RETURN HOME PLANNING: the railway owned by a staging flow, nothing yet running
                railway.setStagingInProgress(true);

                try
                {
                    Components.run(offered::doubleClickTheFirst);

                    Thread.sleep(3000);

                    assertFalse(railway.runs().isAlreadyUnderway(sent),
                        "the Auto tab sent " + sent.getName() + " by hand while Return Home was planning (RSA-C2):"
                            + " asked " + answering.asked());
                }
                finally
                {
                    railway.setStagingInProgress(false);
                }

                // THE CONTROL: at rest the same double-click sends it
                final OfferedPaths atRest = anAutoTabListOfPaths(ui);
                final Locomotive control = atRest.train;

                Components.run(atRest::doubleClickTheFirst);

                Settle.until(() -> railway.runs().isAlreadyUnderway(control), 15000);

                assertTrue(railway.runs().isAlreadyUnderway(control), "precondition: the double-click sends nothing"
                    + " even at rest, so this claim cannot tell a refusal from a broken door: asked "
                    + answering.asked());
            }
        }, testNoSetupEditDuringARun::stopWhatTheClaimSent);
    }

    /**
     * The Auto tab offers no paths while Return Home owns the railway, so the offer and the double-click's refusal
     * agree; the list is hidden then, as it is while autonomy runs.
     *
     * MUTATION: let the Auto tab show its paths while Return Home plans, and this fails.
     */
    @Test
    public void testTheAutoTabOffersNoPathsWhileReturnHomeOwnsTheRailway() throws Exception
    {
        final Layout[] railway = new Layout[1];

        SandboxedWindow.with("live-snapshot", ui ->
        {
            railway[0] = ui.getModel().getAutoLayout();

            final JList<?> offered = anAutoTabListOfPaths(ui).list;

            assertTrue(Components.onTheEventThread(offered::isVisible), "precondition: at rest the Auto tab shows no"
                + " paths, so this claim cannot tell");

            // RETURN HOME PLANNING, and the Auto tab refreshed as the press refreshes it
            railway[0].setStagingInProgress(true);

            ui.repaintAutoLocList(true);

            Settle.until(() -> !anAutoTabListIsShowing(ui), 10000);

            assertFalse(anAutoTabListIsShowing(ui), "the Auto tab still offers paths to double-click while Return"
                + " Home owns the railway, and the double-click then does nothing, saying nothing (RSA2-C3)");
        }, ui ->
        {
            if (railway[0] != null) railway[0].setStagingInProgress(false);
        });
    }

    /** Whether any train's list of paths on the Auto tab is showing, read on the event thread. */
    private static boolean anAutoTabListIsShowing(final TrainControlUI ui)
    {
        return Components.onTheEventThread(() ->
        {
            for (AutonomyLocomotiveStatus card : autoTabCards(ui))
            {
                if (((Component) onTheCard(card, "locAvailPaths")).isVisible()) return true;
            }

            return false;
        });
    }

    /**
     * Closing TrainControl while trains run warns, lets the operator keep it open, and changes nothing about the trains
     * (Adam: *"If autonomy, display a warning popup to the user allowing them to keep the app open, or to proceed to
     * close.  For simplicity, don't change train state here."*).  Keeping the window open must not end the run.
     *
     * MUTATION: let the close stop the run before it asks, and this fails.
     */
    @Test
    public void testClosingWhileTrainsRunWarnsAndLeavesTheTrainsAlone() throws Exception
    {
        final SecurityManager guardWas = System.getSecurityManager();

        try
        {
            // NO EXIT, whatever happens: an answer the claim did not mean to give must not end the test's JVM
            System.setSecurityManager(new NoExit());

            SandboxedWindow.with("live-snapshot", ui ->
            {
                final Layout railway = ui.getModel().getAutoLayout();

                // AUTONOMY RUNNING, as Start leaves it
                Reflect.set(Layout.class, railway, "running", true);

                try (Answering answering = Answering.start(question -> Answering.press(Questions.NO)))
                {
                    assertTrue(railway.isRunning(), "precondition: the railway does not read as running");

                    Components.run(() -> MainWindow.call(ui, "WindowClosed", (Object) null));

                    assertTrue(answering.asked().contains(I18n.t("autolayout.ui.confirmExitAutonomyRunning")),
                        "closing while trains run did not warn in its own words: asked " + answering.asked());

                    assertTrue(ui.isDisplayable(), "the window closed although the operator chose to keep it open");

                    assertTrue(railway.isAutoRunning(), "closing, and then keeping TrainControl open, stopped autonomy"
                        + " - the close changed the trains' state before it asked (RSA-C7)");

                    assertFalse((Boolean) Reflect.getRun(ui, "gracefulStopRequested"), "the close pressed Graceful"
                        + " Stop before it asked (RSA-C7)");
                }
                finally
                {
                    Reflect.set(Layout.class, railway, "running", false);
                }
            });
        }
        finally
        {
            System.setSecurityManager(guardWas);
        }
    }

    /**
     * A page ticked out and back in from the Autonomy menu keeps its timetable entries: the tick's findings check puts
     * the set-aside entries back into the stored timetable, and the reload's fold of the railway built without the page
     * must not write over them.  Driven through the menu as a click opens it.
     *
     * MUTATION: let a build for inspection keep what it settled, and this fails.
     */
    @Test
    public void testAPageTickedBackInFromTheAutonomyMenuKeepsItsEntries() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final String page = "2 - Bottom";

            // ITS LINK SWITCHED OFF FIRST: a pairing left pointing at a page out is blocking, and the reload then keeps
            // the railway running
            // AN ENTRY ON THE PAGE, and the railway built with it
            String[] leg = switchOffTheLinkAndFindALegOn(session, page);

            JSONArray stored = new JSONArray(String.valueOf(session.fold().getGlobal("timetable")));

            assertTrue(stored.length() > 0, "precondition: the frozen railway keeps no timetable");

            final int entries = stored.length() + 1;

            final String entry = leg[0] + " -> " + leg[1];

            stored.put(anEntryOver(leg, stored.getJSONObject(0).optString("loc"), 1, 5));

            session.fold().setGlobal("timetable", stored);

            answeringYes(ui::rebuildRunningLayoutFromSetup);

            assertEquals(ui.getModel().getAutoLayout().getTimetable().size(), entries, "precondition: the railway was"
                + " not built with the entry on " + page);

            // OUT AND BACK IN, from the Autonomy menu
            answeringYes(() -> tickFromTheAutonomyMenu(ui, page));

            assertTrue(ui.getAutonomySession().getStore().getExcludedPages().contains(page), "precondition: the menu"
                + " did not tick " + page + " out");

            answeringYes(() -> tickFromTheAutonomyMenu(ui, page));

            AutonomySession now = ui.getAutonomySession();

            assertFalse(now.getStore().getExcludedPages().contains(page), "precondition: the menu did not tick " + page
                + " back in");

            String kept = String.valueOf(now.fold().getGlobal("timetable"));

            assertTrue(kept.contains("\"" + leg[0] + "\"") && kept.contains("\"" + leg[1] + "\""), "the entry on " + page
                + " (" + entry + ") was lost when the page was ticked back in from the Autonomy menu (RSA8-B1): " + kept);

            assertEquals(ui.getModel().getAutoLayout().getTimetable().size(), entries, "the railway rebuilt with "
                + page + " back does not run its entry (RSA8-B1)");
        });
    }

    /** What Stop All sends with one train moving: every train, that train, and its speed 0 twice. */
    private static final String STOP_ALL = "stop every train, stop the train, speed 0, speed 0";

    /**
     * Yes to "This stops every train" stops a train driven by hand where leaving the page out makes the setup unusable, so
     * that nothing is loaded, and has stopped it before that is said (OB-855).
     *
     * MUTATION: in `AutonomyMenu.pagesMenu`, take the stop after the Yes out, and this fails.
     */
    @Test
    public void testLeavingOutAPageStopsATrainWhereTheSetupCannotBeUsedWithoutIt() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final Layout railway = loaded(ui);

            assertEquals(tickOutWhileATrainIsDriven(ui, "1 - Main", "ui.yes",
                I18n.t("autosetup.ui.errorCannotBuildDetailOne")), STOP_ALL, "sent after the Yes");

            assertSame(ui.getModel().getAutoLayoutIfLoaded(), railway, "precondition: the setup was loaded without the page");
        });
    }

    /**
     * The same where the setup cannot be saved: the train has stopped before the failure is said.
     *
     * MUTATION: in `AutonomyMenu.pagesMenu`, stop the trains after the save, and this fails.
     */
    @Test
    public void testLeavingOutAPageStopsATrainBeforeAFailedSaveIsSaid() throws Exception
    {
        if (!System.getProperty("os.name", "").startsWith("Windows")) throw new SkipException(
            "an open file refuses a write only on Windows");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            loaded(ui);

            switchOffTheLinkAndFindALegOn(ui.getAutonomySession(), "2 - Bottom");

            try (RandomAccessFile held = new RandomAccessFile(new File(ui.localLayoutPath(),
                "config/autonomy/setup.json"), "r"))
            {
                assertEquals(tickOutWhileATrainIsDriven(ui, "2 - Bottom", "ui.yes", "setup.json"), STOP_ALL,
                    "sent after the Yes");
            }
        });
    }

    /**
     * No leaves the train, the page and its tick as they were, and sends nothing.
     *
     * MUTATION: in `AutonomyMenu.pagesMenu`, stop the trains before the question, and this fails.
     */
    @Test
    public void testNoToLeavingOutAPageLeavesTheTrainAlone() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            loaded(ui);

            assertEquals(tickOutWhileATrainIsDriven(ui, "1 - Main", "ui.no", null), "",
                "sent after the No");

            assertFalse(ui.getAutonomySession().getStore().getExcludedPages().contains("1 - Main"), "No left the page out");
        });
    }

    /**
     * Where the setup loads without the page, Yes stops the trains once; one set off again before the load is through is
     * stopped by the load, as by any other.
     *
     * MUTATION: in `TrainControlUI.autonomyLoadedFromDiagram`, leave out `stopOrdered`, and Stop All is sent twice; or
     * the stop where a train moves, and the one set off again drives on; or leave `stopOrdered` set after the reload,
     * and the next load sends no Stop All.
     */
    @Test
    public void testLeavingOutAPageStopsTheTrainsOnceWhereTheSetupLoads() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final Layout railway = loaded(ui);
            final Locomotive train = aDrivenTrain(ui);

            switchOffTheLinkAndFindALegOn(ui.getAutonomySession(), "2 - Bottom");

            assertEquals(tickOutWhileATrainIsDriven(ui, "2 - Bottom", "ui.yes", null), STOP_ALL, "sent after the Yes");

            assertNotSame(ui.getModel().getAutoLayoutIfLoaded(), railway, "precondition: the setup was not loaded again");

            // The page back in, and the train set off again as the railway is built
            MarklinControlStation.whileParsingForTest = () ->
            {
                Settle.until(() -> train.getSpeed() == 0, 10000);
                train.setSpeed(20);
            };
            try
            {
                String sent = tickOutWhileATrainIsDriven(ui, "2 - Bottom", "ui.yes", null);

                assertTrue(sent.endsWith("speed 20, " + STOP_ALL), "the train set off again was not stopped: " + sent);
            }
            finally
            {
                MarklinControlStation.whileParsingForTest = null;
            }

            final List<String> loading = Collections.synchronizedList(new ArrayList<>());

            ((MarklinControlStation) ui.getModel()).setSentMessageObserver(message -> loading.add(asSent(message)));
            answeringYes(() -> ui.getAutonomyViewerPanel().load(ui.getActiveDiagramConfiguration(), true));

            assertTrue(Settle.until(() -> loading.contains("stop every train"), 5000), "the next load sent no Stop All: "
                + loading);
        });
    }

    /** The railway of the setup loaded, as at a start with autonomy in use. */
    private static Layout loaded(TrainControlUI ui) throws Exception
    {
        answeringYes(ui::rebuildRunningLayoutFromSetup);

        assertTrue(ui.isAutonomyLoaded(), "precondition: autonomy is not loaded");

        return ui.getModel().getAutoLayoutIfLoaded();
    }

    private static Locomotive aDrivenTrain(TrainControlUI ui)
    {
        return ui.getModel().getLocByName(ui.getModel().getLocList().get(0));
    }

    /**
     * Drives a train by hand, clicks the page's tick in the Autonomy menu, answers the question that stops every train with
     * `answer`, and returns what went to the station from the click on.  Whatever is said after a Yes must find the train
     * stopped, and `then` (or null) must be part of it.
     */
    private static String tickOutWhileATrainIsDriven(TrainControlUI ui, String page, String answer, String then)
        throws Exception
    {
        final MarklinControlStation model = (MarklinControlStation) ui.getModel();
        final Locomotive train = aDrivenTrain(ui);
        final String question = I18n.f("autosetup.ui.confirmExcludeStopsTrains", "1");
        final List<String> sent = Collections.synchronizedList(new ArrayList<>());
        final List<String> saidUnderWay = Collections.synchronizedList(new ArrayList<>());
        final boolean yes = answer.equals("ui.yes");

        train.setSpeed(30);
        model.setSentMessageObserver(message -> sent.add(asSent(message)));

        try (Answering answering = Answering.start(message ->
        {
            if (message.equals(question)) return Answering.press(I18n.t(answer));

            if (!Settle.until(() -> train.getSpeed() == 0, 3000)) saidUnderWay.add(message);

            return Answering.pressAt(0);
        }))
        {
            Components.run(() -> tickFromTheAutonomyMenu(ui, page));
            Components.drain(6);

            assertEquals(answering.asked().stream().filter(question::equals).count(), 1L, "the question that stops every"
                + " train was not asked once: " + answering.asked());
            assertTrue(then == null || answering.asked().stream().anyMatch(message -> message.contains(then)),
                "precondition: not said: " + then + ": " + answering.asked());
            assertEquals(saidUnderWay, Collections.emptyList(), "said with the train still driving after the Yes");
        }

        // The stop has a thread of its own: its last speed is waited for
        if (yes) assertTrue(Settle.until(() -> train.getSpeed() == 0 && sent.stream().filter("speed 0"::equals).count() > 1,
            5000), "the train drives on after the Yes at " + train.getSpeed() + ": " + sent);
        else assertEquals(train.getSpeed(), 30, "No changed the train's speed");

        Components.settle();
        model.setSentMessageObserver(null);

        return String.join(", ", sent);
    }

    /** A message to the station in the words of `STOP_ALL`; any other as it is. */
    private static String asSent(CS2Message message)
    {
        if (message.getCommand() == CS2Message.CMD_SYSTEM)
        {
            if (message.getSubCommand() == CS2Message.CMD_SYSSUB_HALT) return "stop every train";
            if (message.getSubCommand() == CS2Message.CMD_SYSSUB_TRAINSTOP) return "stop the train";
        }

        final byte[] data = message.getData();

        return message.getCommand() == CS2Message.CMD_LOCO_VELOCITY && data.length == 6
            ? "speed " + ((data[4] & 0xFF) << 8 | data[5] & 0xFF) / 10 : message.toString();
    }

    /** Switches off the link to the page, then returns the start and end of a leg of the railway built on that page. */
    private static String[] switchOffTheLinkAndFindALegOn(AutonomySession session, String page)
    {
        final TileKey link = new TileKey("1 - Main", 15, 5);

        assertTrue(Components.onTheEventThread(() ->
        {
            session.directions().setPortalDisabled(link, true);

            return session.directions().isDisabledLink(link);
        }), "precondition: the link to " + page + " could not be switched off");

        final JSONObject built = new JSONObject(session.buildConfiguration());
        final Set<String> onThePage = new HashSet<>();

        for (Object o : built.getJSONArray("points"))
        {
            JSONObject point = (JSONObject) o;

            if (point.optString("square", "").startsWith(page + ":")) onThePage.add(point.getString("name"));
        }

        for (Object o : built.getJSONArray("edges"))
        {
            JSONObject edge = (JSONObject) o;
            String[] leg = {edge.getString("start"), edge.getString("end")};

            if (onThePage.containsAll(Arrays.asList(leg))) return leg;
        }

        throw new AssertionError("precondition: no edge on " + page);
    }

    /** A timetable entry that sends the train over this leg. */
    private static JSONObject anEntryOver(String[] leg, String train, long executionTime, long secondsToNext)
    {
        return new JSONObject().put("loc", train).put("executionTime", executionTime).put("secondsToNext",
            secondsToNext)
            .put("path", new JSONArray().put(new JSONObject().put("start", leg[0]).put("end", leg[1])));
    }

    /** The Autonomy menu's top-level items as an opening builds them, by their text. */
    private static Map<String, JMenuItem> autonomyMenuItems(TrainControlUI ui)
    {
        final Map<String, JMenuItem> items = new LinkedHashMap<>();

        Components.run(() -> inTheAutonomyMenu(ui, menu ->
        {
            for (Component part : menu.getMenuComponents())
            {
                if (part instanceof JMenuItem) items.put(((JMenuItem) part).getText(), (JMenuItem) part);
            }
        }));

        return items;
    }

    /** Opens the Autonomy menu, so it builds itself as it does for the operator, looks, and closes it; on the event thread. */
    private static void inTheAutonomyMenu(TrainControlUI ui, Consumer<JMenu> look)
    {
        final JMenu autonomy = MainWindow.menu(ui, "autosetup.ui.menuAutonomy");

        autonomy.setSelected(true);

        try
        {
            look.accept(autonomy);
        }
        finally
        {
            autonomy.setSelected(false);
        }
    }

    /**
     * The Autonomy menu's "Pages with Autonomy Enabled" item for this page, clicked: the menu opened as a click opens it -
     * which builds its items - and the page's tick fired.
     */
    private static void tickFromTheAutonomyMenu(TrainControlUI ui, String page)
    {
        inTheAutonomyMenu(ui, menu ->
            Menus.item((JMenu) Menus.item(menu, I18n.t("autosetup.ui.btnExcludePage")), page).doClick(0));
    }

    /**
     * In a simulation Start Autonomy asks nothing about Simulate, even with it turned off in code, and the run starts:
     * a simulation simulates, so the old "Simulate is not ticked" question is gone (FR-267).
     *
     * MUTATION: ask before a run in a simulation with Simulate off, in `TrainControlUI.refusedToSendATrain`, and this
     * fails.
     */
    @Test
    public void testStartingInASimulationAsksNothingAboutSimulate() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            assertTrue(ui.getModel().isSimulation(), "precondition: the window is not a simulation");

            // SIMULATE TURNED OFF IN CODE, where the old question asked
            Components.run(() -> ui.getModel().getAutoLayout().setSimulate(false));

            // SOMEBODY THERE to be asked
            MainWindow.call(ui, "setUnattended", false);

            try (Answering answering = sayingYes())
            {
                Components.run(() -> MainWindow.press(ui, "startAutonomyActionPerformed"));

                Components.drain(6);

                assertEquals(answering.asked(), Collections.emptyList(), "Start in a simulation asked first");
                assertTrue(Components.waitFor(() -> ui.getModel().getAutoLayout().isAutoRunning(), 10000),
                    "Start in a simulation did not start the run");
            }
        }, ui -> MainWindow.call(ui, "setUnattended", true));
    }

    /**
     * A session started in simulation has Echo Sent Commands on (Adam: "auto-enable echo in simulate too"): without it
     * the simulation answers nothing it sends, so autonomy cannot run there.  Where the stored choice was off, it says
     * so.
     *
     * MUTATION: take the stored choice as it is, and this fails.
     */
    @Test
    public void testASimulationStartsWithEchoOn() throws Exception
    {
        boolean echoWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

        boolean storedWas = TrainControlUI.getPrefs().getBoolean(Preference.ECHO_COMMANDS.key, false);

        SandboxedWindow.with("live-snapshot", ui ->
        {
            assertTrue(ui.getModel().isSimulation() && ui.getModel().isDebug(), "precondition: the window is not a"
                + " debug simulation");

            // THE STORED CHOICE OFF, and somebody there to be told
            TrainControlUI.getPrefs().putBoolean(Preference.ECHO_COMMANDS.key, false);

            MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;

            MainWindow.call(ui, "setUnattended", false);

            try (Answering answering = sayingYes())
            {
                // THE START'S DEBUG MENU, which reads the stored choice; LayoutMenus mounts it
                Components.run(() -> Reflect.call(LayoutMenus.class, ui.layoutMenus(), "mountDebugMenu"));

                answering.awaitAsked(1, 5000);

                assertTrue(MarklinControlStation.DEBUG_SIMULATE_PACKETS, "a session started in"
                    + " simulation has Echo Sent Commands off, so the simulation answers nothing it sends");

                assertTrue(answering.asked().contains(I18n.t("ui.main.infoEchoTurnedOn")), "echo was turned on without"
                    + " a word: " + answering.asked());
            }
        }, ui ->
        {
            MainWindow.call(ui, "setUnattended", true);

            MarklinControlStation.DEBUG_SIMULATE_PACKETS = echoWas;

            TrainControlUI.getPrefs().putBoolean(Preference.ECHO_COMMANDS.key, storedWas);
        });
    }

    /**
     * Start Timetable stops at an entry the railway cannot run, and the window says which and why (Adam: "stop the
     * timetable run upon encountering an invalid path, and let the user know").  So too after a Graceful Stop pressed
     * earlier in the session, whose flag kept the dialog from being shown.
     *
     * MUTATION: say the run stopped without its reason, and this fails.
     */
    @Test
    public void testATimetableStoppedAtAnEntryItCannotRunSaysWhy() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final String page = "2 - Bottom";

            // ITS LINK SWITCHED OFF FIRST, so the page can be ticked out
            // AN ENTRY ON THE PAGE, FIRST, for the train of the railway's own entry - which stands where that one starts
            String[] leg = switchOffTheLinkAndFindALegOn(session, page);

            JSONArray stored = new JSONArray(String.valueOf(session.fold().getGlobal("timetable")));

            assertTrue(stored.length() > 0, "precondition: the frozen railway keeps no timetable");

            JSONArray table = new JSONArray().put(anEntryOver(leg, stored.getJSONObject(0).optString("loc"), 0, 0));

            for (int i = 0; i < stored.length(); i++) table.put(stored.get(i));

            session.fold().setGlobal("timetable", table);

            answeringYes(ui::rebuildRunningLayoutFromSetup);

            // THE PAGE OUT, from the Autonomy menu: the railway's first entry cannot run
            answeringYes(() -> tickFromTheAutonomyMenu(ui, page));

            Layout running = ui.getModel().getAutoLayout();

            assertFalse(running.getTimetable().get(0).isRunnable(), "precondition: the railway can run the entry on the"
                + " page left out");

            final String why = running.getTimetable().get(0).whyNotRunnable();

            // A GRACEFUL STOP PRESSED EARLIER IN THE SESSION
            Reflect.setRun(ui, "gracefulStopRequested", true);

            // START TIMETABLE, somebody there to be told
            MainWindow.call(ui, "setUnattended", false);

            try (Answering answering = sayingYes())
            {
                Components.run(() -> MainWindow.press(ui, "executeTimetableActionPerformed"));

                final String said = I18n.f("autolayout.ui.errorTimetableStoppedBecause", 1, why);

                Settle.until(() -> answering.asked().contains(said), 60000);

                // SAYING MORE WHEN IT FAILS: the railway's state and the log's end go into the message, for a red that
                // shows only in a full battery
                if (!answering.asked().contains(said))
                {
                    Layout now = ui.getModel().getAutoLayoutIfLoaded();

                    String log = logged();

                    fail("the timetable did not stop at the entry it cannot run and say why (RSA9-B1): "
                        + answering.asked()
                        + "; running " + (now == null ? "no railway" : String.valueOf(now.isRunning()))
                        + "; the railway the precondition read is the one now: " + (now == running)
                        + "; its first entry runnable now: " + (now == null || now.getTimetable().isEmpty() ? "-"
                        : String.valueOf(now.getTimetable().get(0).isRunnable()))
                        + "; the log's end: " + log.substring(Math.max(0, log.length() - 4000)));
                }
            }
        }, ui -> MainWindow.call(ui, "setUnattended", true));
    }

    /**
     * The Autonomy menu grays what changes the setup while autonomy runs, saying why on one line, and gives it back at
     * rest (Adam, MT-613: "why not grey out the whole menu while running?").  Autonomy Settings stays live - it changes
     * nothing; Export Raw Graph as JSON is grayed with the rest (MT-633).
     *
     * MUTATION: leave the menu live while autonomy runs, or the debug export, and this fails.
     */
    @Test
    public void testTheAutonomyMenuIsGreyedWhileAutonomyRuns() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            Set<String> live = new HashSet<>(Arrays.asList(
                I18n.t("autosetup.ui.menuGlobalSettings")));

            // DURING A RUN
            autonomyIsBusy(ui, true);

            Map<String, JMenuItem> running = autonomyMenuItems(ui);

            assertTrue(running.containsKey(I18n.t("autosetup.ui.btnManage"))
                && running.containsKey(I18n.t("autosetup.ui.btnExcludePage")), "precondition: the Autonomy menu has no"
                + " Manage Configurations or Pages with Autonomy Enabled: " + running.keySet());

            // THE DEBUG EXPORT TOO (MT-633), which the window opened in debug offers
            assertTrue(running.containsKey(I18n.t("autosetup.ui.menuExportRawGraph")), "precondition: the Autonomy menu"
                + " has no Export Raw Graph as JSON: " + running.keySet());

            for (Map.Entry<String, JMenuItem> item : running.entrySet())
            {
                // Force End Autonomy (FR-330) is there only during a run, under the power's rule, not this one
                if (item.getKey().equals(I18n.t("autosetup.ui.menuForceEndAutonomy"))) continue;

                if (live.contains(item.getKey()))
                {
                    assertTrue(item.getValue().isEnabled(), item.getKey() + " was greyed while autonomy ran, though it"
                        + " changes nothing");

                    continue;
                }

                assertFalse(item.getValue().isEnabled(), item.getKey() + " is live in the Autonomy menu while autonomy"
                    + " runs (MT-613, MT-626)");

                String why = I18n.t("ui.main.errorNoEditsWhileRunning");

                String tip = String.valueOf(item.getValue().getToolTipText());

                assertTrue(tip.contains(why) && !tip.contains("width"), item.getKey() + " greyed while autonomy runs does"
                    + " not say why on one line (MT-613): " + tip);
            }

            // AT REST
            autonomyIsBusy(ui, false);

            Map<String, JMenuItem> rest = autonomyMenuItems(ui);

            for (String key : new String[] {"autosetup.ui.btnManage", "autosetup.ui.btnExcludePage"})
            {
                assertTrue(rest.get(I18n.t(key)).isEnabled(), I18n.t(key) + " stayed greyed with autonomy stopped");
            }
        }, ui -> autonomyIsBusy(ui, false));
    }

    /**
     * The Layout menu grays what changes the diagram or the folder while autonomy runs, saying why, and gives each back
     * at rest (Adam: "Grey layout: grey the relevant options, but we need to keep open CS3 web app available").
     * Opening the folder, the pop-outs, the picture and the CS3 web app are left as they were.
     *
     * MUTATION: leave the menu live while autonomy runs, and this fails; so does a grayed item left gray at rest.
     */
    @Test
    public void testTheLayoutMenuIsGreyedWhileAutonomyRuns() throws Exception
    {
        String[] greyed = {"chooseLocalDataFolderMenuItem", "modifyLocalLayoutMenu",
            "initializeLocalLayoutMenuItem", "switchCSLayoutMenuItem", "downloadCSLayoutMenuItem"};

        String[] kept = {"showCurrentLayoutFolderMenuItem", "popUpAllMenuItem", "exportDiagramItem", "openCS3AppMenuItem"};

        SandboxedWindow.with("live-snapshot", ui ->
        {
            String why = I18n.t("ui.main.errorNoEditsWhileRunning");

            // AT REST, as the operator finds it
            Map<String, Object[]> rest = layoutMenuAsOpened(ui, greyed, kept);

            assertTrue((Boolean) rest.get("modifyLocalLayoutMenu")[0] && (Boolean) rest.get("chooseLocalDataFolderMenuItem")[0],
                "precondition: Manage Pages or the folder's item is grey at rest, so greying them shows nothing");

            // DURING A RUN
            autonomyIsBusy(ui, true);

            Map<String, Object[]> running = layoutMenuAsOpened(ui, greyed, kept);

            for (String name : greyed)
            {
                assertFalse((Boolean) running.get(name)[0], name + " is live on the Layout menu while autonomy runs"
                    + " (Adam, 2026-10-01)");

                assertTrue(String.valueOf(running.get(name)[1]).contains(why), name + " greyed while autonomy runs does"
                    + " not say why: " + running.get(name)[1]);
            }

            for (String name : kept)
            {
                assertEquals(running.get(name)[0], rest.get(name)[0], name + " was greyed or lit by a run, though it"
                    + " changes nothing (Adam, 2026-10-01: \"we need to keep open CS3 web app available\")");
            }

            // AT REST AGAIN
            autonomyIsBusy(ui, false);

            Map<String, Object[]> after = layoutMenuAsOpened(ui, greyed, kept);

            for (String name : greyed)
            {
                assertEquals(after.get(name)[0], rest.get(name)[0], name + " did not come back as it was once autonomy"
                    + " stopped");

                assertEquals(after.get(name)[1], rest.get(name)[1], name + " kept the run's tooltip once autonomy"
                    + " stopped");
            }
        }, ui -> autonomyIsBusy(ui, false));
    }

    /** Opens the Layout menu as the operator does; for each item named, whether it is live and what its tooltip is. */
    private static Map<String, Object[]> layoutMenuAsOpened(final TrainControlUI ui, String[]... names)
        throws Exception
    {
        Components.run(() ->
        {
            JMenu layout = MainWindow.part(ui, "layoutMenu");

            // OPENED, so the guard runs as it does for the operator
            layout.setSelected(true);
            layout.setSelected(false);
        });

        // The Central Station items' owner answers on the event thread, a beat later
        Components.drain(4);

        Map<String, Object[]> out = new LinkedHashMap<>();

        for (String[] group : names)
        {
            for (String name : group)
            {
                // The Layouts menu builds the picture export item itself (FR-339)
                JMenuItem item = "exportDiagramItem".equals(name)
                    ? (JMenuItem) Reflect.get(LayoutMenus.class, ui.layoutMenus(), name) : MainWindow.part(ui, name);

                assertNotNull(item, "precondition: the window has no " + name);

                out.put(name, new Object[] {item.isEnabled(), item.getToolTipText()});
            }
        }

        return out;
    }

    /**
     * Export after a run writes where the run left the trains and the settings as they now are, folding the running
     * railway in first as New Configuration does; an export after a run is the only kind, since Export waits for
     * autonomy.
     *
     * MUTATION: export the file as it is, and this fails.
     */
    @Test
    public void testExportAfterARunWritesWhereTheTrainsAre() throws Exception
    {
        final File out = new File(Files.createTempDirectory("rsa11-b1").toFile(), "export.json");

        out.getParentFile().deleteOnExit();
        out.deleteOnExit();

        SandboxedWindow.with("live-snapshot", ui ->
        {
            assertNotNull(ui.getActiveDiagramConfiguration(), "precondition: no configuration runs");

            // A TRAIN THE RUN MOVED, and the pace changed on the Auto tab - on the railway alone
            final Layout railway = ui.getModel().getAutoLayout();

            final String[] at = moveATrainAsARunDoes(railway);
            final String moved = at[0];
            final String toSquare = at[1];
            final int delay = railway.getMaxDelay() + 5;

            Components.run(() -> railway.setMaxDelay(delay));

            // EXPORT, AT REST, into the file
            try (Answering answering = sayingYes().choosing(out))
            {
                Components.run(() -> ui.getAutonomyViewerPanel().exportConfiguration());

                Settle.until(() -> out.length() > 0, 10000);

                assertTrue(out.length() > 0, "precondition: Export wrote nothing");

                JSONObject written = DiskState.json(out).getJSONObject("configuration");

                JSONObject there = written.getJSONObject("points").optJSONObject(toSquare);

                JSONObject loc = there == null ? null : there.optJSONObject(AutonomyBuilder.LOCOMOTIVE);

                assertTrue(loc != null && moved.equals(loc.optString("name")),
                    "Export after a run wrote " + moved + " where it stood before the run, not on " + toSquare
                        + " where the run left it (RSA11-B1)");

                assertEquals(written.getJSONObject("globals").optInt("maxDelay"), delay, "Export after a run wrote the pace"
                    + " as it was at the load (RSA11-B1)");
            }
        });
    }

    /** Moves a standing train to an empty station on the railway alone, as a run does: its name, and its square now. */
    private static String[] moveATrainAsARunDoes(Layout railway)
    {
        final Point from = firstPoint(railway, point -> point.getCurrentLocomotive() != null);

        assertNotNull(from, "precondition: no train stands on the railway");

        final Point to = firstPoint(railway, point -> point.isDestination() && point.isActive()
            && point.getCurrentLocomotive() == null && !point.isSamePlaceAs(from) && point.getSquare() != null);

        assertNotNull(to, "precondition: no empty station on the railway");

        final String train = from.getCurrentLocomotive().getName();

        Components.run(() -> railway.moveLocomotive(train, to.getName(), false));

        return new String[] {train, to.getSquare()};
    }

    /**
     * Start Timetable pressed while autonomy's trains are still finishing after a Graceful Stop is refused, and the
     * stop being carried out is not forgotten: the strip's grayed Graceful Stop must stay gray for the rest of the
     * coast-down, so the flag is lowered once that refusal has passed, as Return Home lowers its own.
     *
     * MUTATION: lower it at the press, and this fails.
     */
    @Test
    public void testStartTimetableInAGracefulStopKeepsTheStop() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            // A GRACEFUL STOP BEING CARRIED OUT: autonomy busy, the stop asked for
            autonomyIsBusy(ui, true);

            Reflect.setRun(ui, "gracefulStopRequested", true);

            try (Answering answering = sayingYes())
            {
                Components.run(() -> MainWindow.press(ui, "executeTimetableActionPerformed"));

                // THE REFUSAL, shown by the press's posted task: its dialog pumps the event thread, so a flush behind it
                // returns while it is still up - waited for, and then the task's end
                String busy = I18n.t("autolayout.ui.errorWaitForActiveLocomotivesToStop");

                Settle.until(() -> answering.asked().contains(busy), 10000);

                Components.drain(6);

                assertTrue(answering.asked().contains(busy), "precondition: Start Timetable was not refused while"
                    + " autonomy was busy: " + answering.asked());

                assertTrue((Boolean) Reflect.getRun(ui, "gracefulStopRequested"), "Start Timetable, refused while the"
                    + " trains finish a Graceful Stop, forgot the stop (RSA11-C1)");
            }
        }, ui -> autonomyIsBusy(ui, false));
    }

    /**
     * The Auto tab refuses a setting while autonomy is busy, not only while a train runs: during Return Home's planning
     * nothing moves yet, but a setting written then goes under the plan, from the Autonomy Settings item the menu
     * leaves live.
     *
     * MUTATION: ask the railway alone, and this fails.
     */
    @Test
    public void testTheAutoTabRefusesASettingWhileAutonomyIsBusy() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();

            assertFalse(railway.isRunning(), "precondition: the railway runs");

            final int was = railway.getMaxActiveTrains();

            // AUTONOMY BUSY, as Return Home's planning leaves it, nothing moving
            autonomyIsBusy(ui, true);

            try (Answering answering = sayingYes())
            {
                // THE TRAINS-AT-ONCE SLIDER MOVED AND LET GO, through its own handler
                final JSlider trains = MainWindow.part(ui, "maxActiveTrains");

                Components.run(() ->
                {
                    trains.setValue(was == trains.getMaximum() ? was - 1 : was + 1);

                    MainWindow.call(ui, "maxActiveTrainsMouseReleased", (Object) null);
                });

                Components.drain(6);

                assertEquals(railway.getMaxActiveTrains(), was, "a setting was written while autonomy was busy, nothing"
                    + " moving (RSA12-C1); said: " + answering.asked());

                assertTrue(answering.asked().contains(I18n.t("ui.main.errorNoEditsWhileRunning")), "the refusal"
                    + " was not said: " + answering.asked());
            }
        }, ui -> autonomyIsBusy(ui, false));
    }

    /**
     * Layouts > Create New Layout is refused while autonomy runs, before its folder window opens, as every other Layout
     * menu door that changes the diagram is (MT-141).
     *
     * MUTATION: open the folder window whatever runs, and this fails; so does `RunGates.refuseWhileARunHoldsTheSetup`
     * giving a layout door the locomotive sentence again (OB-370).
     */
    @Test
    public void testCreateNewLayoutWaitsForAutonomyToStop() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            // A RUN UNDER WAY
            dispatchATrain(ui, null);

            assertTrue(ui.getModel().isAutonomyRunning(), "precondition: no run is under way");

            try (Answering answering = sayingYes())
            {
                Components.run(() -> MainWindow.press(ui, "initializeLocalLayoutMenuItemActionPerformed"));

                // WHATEVER IT SHOWS, from a task it posts too: waited for, then flushed
                Settle.until(() -> !answering.asked().isEmpty() || !answering.choosers().isEmpty(), 5000);

                Thread.sleep(1000);

                Components.drain(6);

                assertTrue(answering.choosers().isEmpty(), "Create New Layout opened its folder window while autonomy"
                    + " ran (RSA13-B2): " + answering.choosers().size() + "; said: " + answering.asked());

                assertTrue(answering.asked().contains(I18n.t("ui.main.errorNoEditsWhileRunning")), "Create New Layout"
                    + " did not say that edits wait for autonomy to stop: " + answering.asked());

                assertFalse(answering.asked().contains(I18n.t("autolayout.ui.errorCannotEditLocomotivesWhileRunning")),
                    "Create New Layout named locomotives, which it does not edit (OB-370): " + answering.asked());
            }
        }, testNoSetupEditDuringARun::stopWhatTheClaimSent);
    }

    /**
     * Once a configuration exists, Manage offers one door to a new one - New Configuration, a copy - and no Add (Adam:
     * "One door: do it").
     *
     * MUTATION: put Add back on Manage, and this fails.
     */
    @Test
    public void testManageOffersOneDoorToANewConfiguration() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            JMenuItem manage = autonomyMenuItems(ui).get(I18n.t("autosetup.ui.btnManage"));

            assertTrue(manage instanceof JMenu, "precondition: the Autonomy menu has no Manage Configurations");

            List<String> offered = new ArrayList<>();

            for (Component part : ((JMenu) manage).getMenuComponents())
            {
                if (part instanceof JMenuItem) offered.add(((JMenuItem) part).getText());
            }

            assertTrue(offered.contains(I18n.t("autosetup.ui.menuNewConfiguration")), "Manage has no New Configuration: "
                + offered);

            assertFalse(offered.contains(I18n.t("autosetup.ui.menuInitialize")), "Manage still offers Add a Configuration"
                + " beside New Configuration - two doors to a new configuration (Adam, 2026-10-01: \"One door: do it\"): "
                + offered);
        });
    }

    /**
     * New Configuration copies the configuration without its trains or its timetable, and everything else as it is -
     * each station's rules, the settings - and the one copied keeps its trains.  It asks only for the name.  Save As
     * keeps the trains' places and the timetable.
     *
     * MUTATION: copy the trains in New Configuration, or drop them in Save As, and this fails.
     */
    @Test
    public void testANewConfigurationCanStartWithoutItsTrains() throws Exception
    {
        String[] trainKeys = {AutonomyBuilder.LOCOMOTIVE, AutonomyBuilder.FACING, "arrivedFrom", "arrivedAlong"};

        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final String running = ui.getActiveDiagramConfiguration();

            assertNotNull(running, "precondition: no configuration runs");

            JSONObject original = new JSONObject(session.getStore().getConfiguration(running).toString());

            assertFalse(placedIn(original).isEmpty(), "precondition: no train is placed in " + running);

            // NEW CONFIGURATION: the name, and nothing else asked
                        List<String> asked = naming(ui.getAutonomyViewerPanel()::newConfiguration, false,
                            "R34 no trains");

            assertEquals(asked, Arrays.asList(I18n.t("autosetup.ui.promptConfigurationName")), "New Configuration asked"
                + " more than the name: " + asked);

            assertTrue(session.getStore().getConfigurationNames().contains("R34 no trains"), "precondition: no copy was"
                + " made: " + asked);

            JSONObject copy = session.getStore().getConfiguration("R34 no trains");

            assertTrue(placedIn(copy).isEmpty(), "New Configuration still has trains placed: " + placedIn(copy));

            JSONObject globals = copy.optJSONObject("globals");

            assertTrue(globals == null || !globals.has("timetable"), "New Configuration still has the timetable");

            // A PAUSED LOCOMOTIVE names a locomotive, so the blank copy must not carry it either
            JSONObject live = session.getStore().getConfiguration(running);

            if (live.optJSONObject("globals") == null) live.put("globals", new JSONObject());

            live.getJSONObject("globals").put(Layout.PAUSED_LOCOMOTIVES,
                new JSONArray(Arrays.asList("R34 paused")));

            session.getStore().configurationFiles().createConfiguration("R34 blank", running, false);

            assertFalse(session.getStore().getConfiguration("R34 blank").getJSONObject("globals")
                .has(Layout.PAUSED_LOCOMOTIVES), "New Configuration still names paused locomotives");

            live.getJSONObject("globals").remove(Layout.PAUSED_LOCOMOTIVES);

            // EVERYTHING ELSE AS IT WAS
            JSONObject points = original.optJSONObject("points");

            JSONObject copied = copy.optJSONObject("points");

            for (String key : points.keySet())
            {
                JSONObject was = new JSONObject(points.getJSONObject(key).toString());
                JSONObject now = new JSONObject(copied.getJSONObject(key).toString());

                for (String train : trainKeys)
                {
                    was.remove(train);
                    now.remove(train);
                }

                assertTrue(was.similar(now), "the copy changed " + key + "'s own rules: " + was + " became " + now);
            }

            assertEquals(placedIn(session.getStore().getConfiguration(running)), placedIn(original), "copying "
                + running + " without its trains took them off " + running);

            // SAVE AS: the same trains and timetable, and again only the name asked
            asked = naming(ui.getAutonomyViewerPanel()::saveAs, false, "R34 as");

            assertEquals(asked, Arrays.asList(I18n.t("autosetup.ui.promptConfigurationName")), "Save As asked more than"
                + " the name: " + asked);

            JSONObject saved = session.getStore().getConfiguration("R34 as");

            assertEquals(placedIn(saved), placedIn(original), "Save As did not keep the trains' places");

            assertEquals(String.valueOf(saved.optJSONObject("globals") == null ? null
                : saved.optJSONObject("globals").opt("timetable")), String.valueOf(original.optJSONObject("globals") == null
                ? null : original.optJSONObject("globals").opt("timetable")), "Save As did not keep the timetable");
        });
    }

    /** Every square of a configuration a train is placed on, and the train's name. */
    private static Map<String, String> placedIn(JSONObject configuration)
    {
        Map<String, String> out = new TreeMap<>();

        JSONObject points = configuration.optJSONObject("points");

        if (points == null) return out;

        for (String key : points.keySet())
        {
            JSONObject point = points.optJSONObject(key);

            if (point == null || !point.has(AutonomyBuilder.LOCOMOTIVE)) continue;

            JSONObject loc = point.optJSONObject(AutonomyBuilder.LOCOMOTIVE);

            out.put(key, loc == null ? point.optString(AutonomyBuilder.LOCOMOTIVE) : loc.optString("name"));
        }

        return out;
    }

    /**
     * New Configuration after a run copies where the trains are now and leaves the configuration running the one the
     * next start resumes; copying the file's record would place a train on a square it had left.
     *
     * MUTATION: copy the file as it is, and this fails.
     */
    @Test
    public void testANewConfigurationAfterARunCopiesWhereTheTrainsAre() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final String running = ui.getActiveDiagramConfiguration();

            assertNotNull(running, "precondition: no configuration runs");

            // A TRAIN THE RUN MOVED, on the railway alone
            final Layout railway = ui.getModel().getAutoLayout();

            final String[] at = moveATrainAsARunDoes(railway);
            final String moved = at[0];
            final String toSquare = at[1];

            // NEW CONFIGURATION, AT REST, named "RSA10 copy"
            // WITH THE TRAINS: this claim is about where they are copied from
            final List<String> asked = naming(ui.getAutonomyViewerPanel()::saveAs, false, "RSA10 copy");

            assertTrue(session.getStore().getConfigurationNames().contains("RSA10 copy"), "precondition: no copy was"
                + " made: " + asked);

            assertEquals(session.getStore().getActiveConfiguration(), running, "New Configuration made the copy the"
                + " configuration the next start resumes, while the window runs " + running + " (RSA10-A1)");

            JSONObject copy = session.getStore().getConfiguration("RSA10 copy").getJSONObject("points");

            JSONObject there = copy.optJSONObject(toSquare);

            JSONObject loc = there == null ? null : there.optJSONObject(AutonomyBuilder.LOCOMOTIVE);

            assertTrue(loc != null && moved.equals(loc.optString("name")), "the copy does not have " + moved + " where the"
                + " run left it, on " + toSquare + " (RSA10-A1)");
        });
    }

    /**
     * Presses this door, which asks for a configuration's name, and gives it each name in turn, answering a question to
     * replace one as asked; returns every question.
     */
    private static List<String> naming(Components.Action door, boolean replace, String... names) throws Exception
    {
        try (Answering answering = Answering.start(namedInTurn(replace, names)))
        {
            Components.run(door);
            Components.drain(6);

            return answering.asked();
        }
    }

    /** Types each name in turn, the last one again after that, and answers the overwrite question. */
    private static Function<String, Answering.Answer> namedInTurn(boolean replace, String... names)
    {
        final Deque<String> left = new ArrayDeque<>(Arrays.asList(names));

        return question ->
        {
            if (question.equals(I18n.t("autosetup.ui.promptConfigurationName")))
            {
                return Answering.type(left.size() > 1 ? left.pop() : left.peek());
            }

            return question.startsWith(before(I18n.t("autosetup.ui.confirmReplaceConfiguration"), "{0}"))
                ? Answering.pressAt(replace ? 0 : 1) : null;
        };
    }

    /**
     * Save As onto another configuration's name warns, naming it; No leaves it as it was and asks for a name again, Yes
     * replaces it with a copy of the current one and changes nothing else, and the current name is not offered as an
     * overwrite.
     *
     * MUTATION: replace without asking, or offer the current name for overwrite, and this fails.
     */
    @Test
    public void testSaveAsReplacesAnotherConfigurationOnlyWhenConfirmed() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final String running = ui.getActiveDiagramConfiguration();

            JSONObject original = new JSONObject(session.getStore().getConfiguration(running).toString());

            // A SPARE WITHOUT TRAINS
            session.getStore().configurationFiles().createConfiguration("R34 old", running, false);

            JSONObject spare = new JSONObject(session.getStore().getConfiguration("R34 old").toString());

            assertTrue(placedIn(spare).isEmpty(), "precondition: the spare has trains");

            final String prompt = I18n.t("autosetup.ui.promptConfigurationName");
            final String warning = I18n.f("autosetup.ui.confirmReplaceConfiguration", "R34 old");

                        // NO: the warning, then the name asked again; the spare is as it was
            List<String> asked = naming(ui.getAutonomyViewerPanel()::saveAs, false, "R34 old", "R34 elsewhere");

            assertEquals(asked, Arrays.asList(prompt, warning, prompt), "Save As onto a saved name did not warn and ask"
                + " again: " + asked);

            assertTrue(new JSONObject(session.getStore().getConfiguration("R34 old").toString()).similar(spare),
                "No changed the configuration it was asked about");

            assertTrue(session.getStore().getConfigurationNames().contains("R34 elsewhere"), "the new name was not saved");

            // YES: replaced by a copy of the current one, the current one unchanged
            asked = naming(ui.getAutonomyViewerPanel()::saveAs, true, "R34 old");

            assertEquals(asked, Arrays.asList(prompt, warning), "Save As onto a saved name did not warn: " + asked);

            assertEquals(placedIn(session.getStore().getConfiguration("R34 old")), placedIn(original), "Yes did not"
                + " replace the configuration with a copy of the current one");

            assertEquals(placedIn(session.getStore().getConfiguration(running)), placedIn(original),
                "replacing changed the current configuration");

            // THE CURRENT NAME is refused, not offered as an overwrite
            asked = naming(ui.getAutonomyViewerPanel()::saveAs, true, running);

            assertFalse(asked.contains(I18n.f("autosetup.ui.confirmReplaceConfiguration", running)), "the current name"
                + " was offered as an overwrite: " + asked);

            assertEquals(placedIn(session.getStore().getConfiguration(running)), placedIn(original),
                "Save As onto its own name changed the configuration");
        });
    }

    /**
     * Start Autonomy forgets a Graceful Stop pressed in an earlier run, so a later run does not read as one whose stop
     * is still being carried out.
     *
     * MUTATION: keep the earlier stop's flag at Start Autonomy's press, and this fails.
     */
    @Test
    public void testStartAutonomyForgetsAnEarlierGracefulStop() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            // A GRACEFUL STOP PRESSED IN AN EARLIER RUN
            Reflect.setRun(ui, "gracefulStopRequested", true);

            final boolean[] after = new boolean[1];

            answeringYes(() -> Components.run(() ->
            {
                MainWindow.press(ui, "startAutonomyActionPerformed");

                after[0] = (Boolean) Reflect.getRun(ui, "gracefulStopRequested");
            }));

            assertFalse(after[0], "Start Autonomy kept the Graceful Stop of an earlier run (RSA10-B1)");
        });
    }

    /**
     * No train is sent while the diagram reloads after a page door (Duplicate Current Page, Add Blank Page, Combine
     * Linked Pages): the one gate refuses from the door's change until the reset has run, and opens again after.
     *
     * MUTATION: leave the refresh out of the gate, count none at the hand-over or none across Combine's worker, and
     * this fails; never count one down, and its last part fails.
     */
    @Test
    public void testNoTrainIsSentWhileAPageDoorReloadsTheDiagram() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final String refreshing = I18n.t("autosetup.ui.errorDiagramRefreshing");

            assertNotEquals(theGateSays(ui, true), refreshing, "precondition: the gate reads a refresh under way at"
                + " rest");

            // DUPLICATE CURRENT PAGE: the gate asked straight after the door's own work, before its reset, and THE RUN
            // DOORS' LAST EVENT-THREAD QUESTION, which a door clicked after Start's own gate meets
            final Object[] said = new Object[2];
            final List<String> asked;

            try (Answering answering = sayingYes())
            {
                Components.run(() ->
                {
                    pageDoor(ui, "duplicateOrRenameCurrentLayout", "RSA23 copy", false, true, false, null);

                    // posted behind the door's own work, which hands over to the refresh
                    SwingUtilities.invokeLater(() ->
                    {
                        said[0] = theGateSays(ui, true);
                        said[1] = MainWindow.call(ui, "refusedForAnEditorOnItsWay");
                    });
                });

                // THE ANSWER POLLED, NOT FLUSHED: the last question's refusal is a modal message, which pumps the flushes behind
                // it while it waits for its OK
                Settle.until(() -> said[1] != null, 10000);

                asked = answering.asked();
            }

            assertEquals(said[0], refreshing, "a train could be sent between Duplicate Current Page and the reset its"
                + " refresh ends in (RSA23-B1)");

            assertEquals(said[1], Boolean.TRUE, "a run door's last question before its dispatch let a train go while the"
                + " diagram reloaded after Duplicate Current Page (RSA23-B1)");

            assertEquals(asked, Arrays.asList(refreshing), "precondition: Duplicate Current Page asked something,"
                + " or the last question did not say why it refused: " + asked);

            waitForTheGateToOpen(ui, "Duplicate Current Page");

            assertTrue(ui.getModel().getLayoutList().contains("RSA23 copy"), "precondition: the page was not"
                + " duplicated");

            // COMBINE LINKED PAGES: its worker writes before it hands over, and the gate refuses from before it starts
            final JComboBox<?> pages = MainWindow.part(ui, "LayoutList");

            Components.run(() -> pages.setSelectedItem("1 - Main"));

            try (Answering answering = Answering.start(question ->
                I18n.t("layout.ui.promptCombinedPageName").equals(question) ? Answering.type("RSA23 combined") : null))
            {
                Components.run(() ->
                {
                    pageDoor(ui, "combineLinkedPages", (Object) null);

                    said[0] = theGateSays(ui, true);
                });

                assertEquals(said[0], refreshing, "a train could be sent while Combine Linked Pages wrote the combined"
                    + " page, before the reset its refresh ends in (RSA23-B1): " + answering.asked());

                waitForTheGateToOpen(ui, "Combine Linked Pages");

                assertTrue(ui.getModel().getLayoutList().contains("RSA23 combined"), "precondition: the pages were not"
                    + " combined: " + answering.asked());
            }
        });
    }

    /** Presses one of the window's page doors, on this thread. */
    private static void pageDoor(TrainControlUI ui, String door, Object... args)
    {
        Reflect.call(ui.layoutFileActions().getClass(), ui.layoutFileActions(), door, args);
    }

    /** Waits up to twenty seconds for the gate to stop saying a refresh is under way, and fails where it does not. */
    private static void waitForTheGateToOpen(TrainControlUI ui, String door) throws Exception
    {
        final String refreshing = I18n.t("autosetup.ui.errorDiagramRefreshing");

        Settle.until(() -> !refreshing.equals(Components.onTheEventThread(() -> theGateSays(ui, true))), 20000);

        assertNotEquals(Components.onTheEventThread(() -> theGateSays(ui, true)), refreshing, "the gate still refuses"
            + " for a refresh long after "
            + door + "'s had ended - a refresh counted and never counted down (RSA23-B1)");
    }

    /**
     * No train is sent between the track editor's Save or Cancel and the reset its refresh ends in: an event queued
     * while the editor's handler ran (a train sent from the diagram, Return Home) must find the refresh counted, not
     * only the hand-over the editor posts as it closes.
     *
     * MUTATION: count the refresh from the posted hand-over alone again, and this fails.
     */
    @Test
    public void testNoTrainIsSentWhileTheTrackEditorHandsOver() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final String refreshing = I18n.t("autosetup.ui.errorDiagramRefreshing");

            try (Answering answering = sayingYes())
            {
                for (final String button : new String[] {"saveButtonActionPerformed", "cancelButtonActionPerformed"})
                {
                    Components.run(() -> ui.openLayoutEditor("1 - Main", false, null));

                    Settle.until(() -> MainWindow.openEditor(ui) != null && MainWindow.openEditor(ui).isDisplayable(),
                        20000);

                    final LayoutEditor editor = MainWindow.openEditor(ui);

                    assertTrue(editor != null && editor.isDisplayable(), "precondition: the track editor did not open: "
                        + answering.asked());

                    final String said = theGateSaidWhilePressing(ui, editor, button);

                    assertFalse(editor.isDisplayable(),
                        "precondition: the editor's " + button + " did not close it: " + answering.asked());

                    assertEquals(said, refreshing, "a train could be sent between the track editor's " + button + " and the"
                        + " reset its refresh ends in (RSA24-C1): " + answering.asked());

                    waitForTheGateToOpen(ui, "the track editor's " + button);
                }
            }
        });
    }

    /**
     * No train is sent between the autonomy editor's Save or Cancel and the hand-over that follows its window closing:
     * an event queued while the editor's handler ran must find the hand-over counted, or after Cancel's "exit without
     * saving" a train sent there runs on the discarded setup, which the next fold writes back.
     *
     * MUTATION: post the hand-over after the window closes, counted nowhere, and this fails.
     */
    @Test
    public void testNoTrainIsSentWhileTheAutonomyEditorHandsOver() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final String refreshing = I18n.t("autosetup.ui.errorDiagramRefreshing");

            for (final String button : new String[] {"saveButtonActionPerformed", "cancelButtonActionPerformed"})
            {
                openTheEditorFor(ui, new TileKey("1 - Main", 22, 6), null);

                final LayoutEditor editor = MainWindow.openEditor(ui);

                assertTrue(editor != null && editor.isDisplayable() && AutonomyEditorPanel.of(editor) != null,
                    "precondition: the autonomy editor did not open");

                final String said;
                final List<String> asked;

                try (Answering answering = sayingYes())
                {
                    said = theGateSaidWhilePressing(ui, editor, button);

                    asked = answering.asked();
                }

                assertFalse(editor.isDisplayable(), "precondition: the autonomy editor's " + button + " did not close it: "
                    + asked);

                assertEquals(said, refreshing, "a train could be sent between the autonomy editor's " + button
                    + " and the hand-over behind it (RSA25-C1): " + asked);

                waitForTheGateToOpen(ui, "the autonomy editor's " + button);
            }
        });
    }

    /**
     * The Auto tab's settings, Execute Timetable and the capture toggle are grayed while autonomy is busy, each saying
     * why, and given back with their own tooltips once it is not (Adam: "Implement the two grey usability fixes").  A
     * click on a grayed setting says nothing.  Graceful Stop offered counts as busy; what Execute Timetable's own press
     * grayed is not given back by the refresh; a control its owner grayed says why too.
     *
     * MUTATION: gray nothing, leave the tooltips, put the refusal up on a grayed click or leave a slider where it was
     * let go, ask the railway alone, give back what another owner grayed, gray Activate Routes with no reason, or leave
     * an owner's gray saying nothing, and this fails.
     */
    @Test
    public void testTheAutoTabIsGreyedWhileAutonomyIsBusy() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();

            assertFalse(railway.isRunning(), "precondition: the railway runs");

            final String wait = I18n.t("autolayout.ui.errorWaitForActiveLocomotivesToStop");
            final String edits = I18n.t("ui.main.errorNoEditsWhileRunning");

            final Map<String, String> atRest = new LinkedHashMap<>();

            for (String name : MainWindow.WAITING_FOR_THE_TRAINS)
            {
                JComponent c = MainWindow.control(ui, name);

                assertTrue(c.isEnabled(), "precondition: " + name + " is greyed at rest");

                atRest.put(name, c.getToolTipText());
            }

            // AUTONOMY BUSY, as Return Home's planning leaves it, nothing moving
            autonomyIsBusy(ui, true);

            refreshWhatWaits(ui);

            for (String name : MainWindow.WAITING_FOR_THE_TRAINS)
            {
                JComponent c = MainWindow.control(ui, name);

                assertFalse(c.isEnabled(), name + " is offered while autonomy is busy");

                assertEquals(c.getToolTipText(), "executeTimetable".equals(name) ? wait : edits,
                    name + " does not say what its door says");
            }

            // AND START TURNS (OB-309)
            assertTrue(MainWindow.showsSomethingRuns(ui), "Start does not show that something runs while autonomy is busy"
                + " (OB-309)");

            // THE ROUTING RULE'S TOOLTIP, set again while grayed, as a load sets it: still says why
            final Object tab = MainWindow.part(ui, "autonomySettingsTab");

            Components.run(() -> Reflect.call(tab.getClass(), tab, "refreshRoutingLogicTooltip"));

            assertEquals(MainWindow.control(ui, "algorithmType").getToolTipText(), edits, "the routing rule's tooltip, set again"
                + " while it is greyed, stopped saying why");

            // A CLICK ON A GRAYED SETTING, through its own listeners: nothing said, nothing written
            try (Answering answering = sayingYes())
            {
                final JSlider trains = MainWindow.part(ui, "maxActiveTrains");

                final int was = railway.getMaxActiveTrains();

                assertEquals(trains.getValue(), was, "precondition: the slider does not show the railway's setting");

                // MOVED AS THE GRAY CAME DOWN, as a drag under way leaves it, and let go
                Components.run(() ->
                {
                    trains.setValue(was == trains.getMaximum() ? was - 1 : was + 1);

                    trains.dispatchEvent(new MouseEvent(trains,
                        MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 5, 5, 1, false,
                        MouseEvent.BUTTON1));
                });

                Components.drain(6);

                // the watcher looks every 150 ms
                Thread.sleep(500);

                assertTrue(answering.asked().isEmpty(),
                    "a click on a greyed setting put up a dialog: " + answering.asked());

                assertEquals(railway.getMaxActiveTrains(), was, "a click on a greyed setting wrote it");

                assertEquals(trains.getValue(), was, "a slider moved as the grey came down kept a value the railway"
                    + " does not have");
            }

            // AT REST AGAIN: each given back, with its own tooltip
            autonomyIsBusy(ui, false);

            refreshWhatWaits(ui);

            for (String name : MainWindow.WAITING_FOR_THE_TRAINS)
            {
                JComponent c = MainWindow.control(ui, name);

                assertTrue(c.isEnabled(), name + " is still greyed once autonomy is not busy");

                assertEquals(c.getToolTipText(), atRest.get(name), name + " did not get its own tooltip back");
            }

            assertFalse(MainWindow.showsSomethingRuns(ui), "Start still shows that something runs, at rest (OB-309)");

            // GRACEFUL STOP OFFERED, as Start leaves it before the railway counts the run
            final JComponent stop = MainWindow.control(ui, "gracefulStop");

            Components.run(() -> stop.setEnabled(true));

            refreshWhatWaits(ui);

            for (String name : MainWindow.WAITING_FOR_THE_TRAINS)
            {
                assertFalse(MainWindow.control(ui, name).isEnabled(), name + " is offered while Graceful Stop is, before the railway"
                    + " counts the run (RSA27-C1, C3)");
            }

            Components.run(() -> stop.setEnabled(false));

            refreshWhatWaits(ui);

            assertTrue(MainWindow.control(ui, "minDelay").isEnabled(), "precondition: the settings are not given back once Graceful"
                + " Stop is not offered");

            // WHAT EXECUTE TIMETABLE'S OWN PRESS GRAYED, before its run is counted: not given back
            final JComponent timetable = MainWindow.control(ui, "executeTimetable");

            Components.run(() -> timetable.setEnabled(false));

            refreshWhatWaits(ui);

            assertFalse(timetable.isEnabled(), "the refresh offered Execute Timetable again between its press and its run"
                + " being counted");

            // AND GRAYED BY ITS OWNER WHILE AUTONOMY IS BUSY - its own run, Return Home's press: it says why, and
            // at rest gets its own tooltip back and stays its owner's to give back
            autonomyIsBusy(ui, true);

            refreshWhatWaits(ui);

            assertEquals(timetable.getToolTipText(), wait, "Execute Timetable, greyed by its owner while autonomy is busy, does"
                + " not say why (RSA27-C3)");

            autonomyIsBusy(ui, false);

            refreshWhatWaits(ui);

            assertFalse(timetable.isEnabled(), "the refresh gave back Execute Timetable, which its owner greyed");

            assertEquals(timetable.getToolTipText(), atRest.get("executeTimetable"), "Execute Timetable, greyed by its owner,"
                + " did not get its own tooltip back");

            Components.run(() -> timetable.setEnabled(true));
        }, ui -> autonomyIsBusy(ui, false));
    }

    /**
     * A run started with Start Autonomy grays what waits for the trains, and its Graceful Stop gives it back once the
     * trains have stopped (Adam: "Implement the two grey usability fixes"): the refreshes at each end of a real run.
     *
     * MUTATION: gray nothing, and this fails.
     */
    @Test
    public void testARunGreysTheAutoTabAndItsStopGivesItBack() throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final String wait = I18n.t("autolayout.ui.errorWaitForActiveLocomotivesToStop");
            final String edits = I18n.t("ui.main.errorNoEditsWhileRunning");

            final Map<String, String> atRest = new LinkedHashMap<>();

            for (String name : MainWindow.WAITING_FOR_THE_TRAINS) atRest.put(name, MainWindow.control(ui, name).getToolTipText());

            // START AUTONOMY, through its own handler
            answeringYes(() -> MainWindow.press(ui, "startAutonomyActionPerformed"));

            final JComponent stop = MainWindow.control(ui, "gracefulStop");

            Settle.until(stop::isEnabled, 10000);

            assertTrue(stop.isEnabled(), "precondition: the run did not start - Graceful Stop is not offered");

            Components.drain(6);

            for (String name : MainWindow.WAITING_FOR_THE_TRAINS)
            {
                JComponent c = MainWindow.control(ui, name);

                assertFalse(c.isEnabled(), name + " is offered while autonomy runs");

                assertEquals(c.getToolTipText(), "executeTimetable".equals(name) ? wait : edits,
                    name + " does not say what its door says while autonomy runs");
            }

            assertTrue(MainWindow.showsSomethingRuns(ui), "Start does not show that autonomy runs (OB-309)");

            // AND THE TRACK DIAGRAM'S STRIP, on the Graceful Stop it stands in for (Adam: "Can we show the spinner next
            // to start/graceful stop on the track diagram viewer page as well?")
            final AutonomyOverlayToggle strip = MainWindow.part(ui, "autonomyOverlayToggle");

            assertNotNull(strip, "precondition: the track diagram has no strip");

            assertTrue(strip.isShowingSomethingRuns(), "the track diagram's Graceful Stop does not show that autonomy runs");

            assertTrue(strip.runningMarkFits(), "the turning mark is taller than the track diagram's button");

            // GRACEFUL STOP, through its own handler, and the trains left to stop
            Components.run(() -> MainWindow.press(ui, "gracefulStopActionPerformed"));

            final JComponent startButton = MainWindow.control(ui, "startAutonomy");

            Settle.until(startButton::isEnabled, 180000);

            assertTrue(startButton.isEnabled(), "precondition: the trains did not stop within three minutes of Graceful Stop");

            Components.drain(6);

            for (String name : MainWindow.WAITING_FOR_THE_TRAINS)
            {
                JComponent c = MainWindow.control(ui, name);

                assertTrue(c.isEnabled(), name + " is still greyed after Graceful Stop stopped the trains");

                assertEquals(c.getToolTipText(), atRest.get(name), name + " did not get its own tooltip back after the run");
            }

            assertFalse(MainWindow.showsSomethingRuns(ui), "Start still shows that something runs after Graceful Stop"
                + " stopped the trains (OB-309)");

            assertFalse(strip.isShowingSomethingRuns(), "the track diagram's Start still shows that something runs after"
                + " Graceful Stop stopped the trains");
        });
    }

    /**
     * Runs the window's `refreshWhatWaitsForTheTrains` on the event thread.
     *
     * @param ui the window
     */
    private static void refreshWhatWaits(final TrainControlUI ui) throws Exception
    {
        Components.run(() -> ((AutonomyLifecycle.Main) ui).refreshWhatWaitsForTheTrains());
    }
}
