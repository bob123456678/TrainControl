package regression;

import java.awt.event.MouseEvent;
import java.awt.Window;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Logger;
import javax.swing.JMenuItem;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.RailwayFold;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.AutonomyConfigurationsPanel;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.autonomy.AutonomyOverlayToggle;
import org.traincontrol.gui.autonomy.TimetableTab;
import org.traincontrol.gui.layout.DiagramMonitorDriver;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Display;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.LogTap;
import support.MainWindow;
import support.Questions;
import support.Reflect;
import support.SavedData;
import support.SettingsWindow;
import support.SourceOf;

/**
 * A setup edit that could not be applied says so, and is still there after the exit (MT-267, MT-326).  The message
 * promises the edit "is used the next time the setup is loaded", so the exit's save must not fold the
 * running layout over it.
 *
 * @author Adam
 */
public class testADeclinedSetupEditSaysSoAndSurvivesTheExit extends FrozenWindowTest
{
    /** A link paired on the snapshot; unpaired, the setup cannot be built. */
    private static final TileKey LINK = new TileKey("1 - Main", 12, 1);

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the viewer panel this asks about needs a display");

        use(FrozenEditor.window("live-snapshot"), "no autonomy configuration on the snapshot");

        loadTheConfiguration();
    }

    /** The window's save changes the run's saved data; the classes after this one in the lane read it. */
    private static final SavedData FOUND = SavedData.take();

    @AfterClass(alwaysRun = true, dependsOnMethods = "closeTheWindow")
    public static void putTheDataBack() throws Exception
    {
        FOUND.putBack();
    }

    /** A rebuild refused because the railway is busy logs the sentence, and records that it was refused (MT-267). */
    @Test
    public void testTheRefusedRebuildSaysSo() throws Exception
    {
        afterARebuild(true, true, heard ->
        {
            assertTrue(said(heard, "autosetup.log.setupEditNotApplied"),
                "the rebuild was refused because the railway is busy and said nothing, so the edit looks"
                + " as though it was made and did not take effect.  Heard: " + heard);

            assertTrue(declined(),
                "the refusal was not recorded, so the save on the way out will fold the running layout"
                + " back over the configuration and delete the edit it could not apply (MT-326)");
        });
    }

    /**
     * The courtesy door, a close that carries no edit, records nothing: `autonomyEditorClosed()` reaches the same
     * rebuild on every close, and recording any decline lost the exit capture of a session where nothing was edited.
     */
    @Test
    public void testACloseThatCarriesNoEditRecordsNothing() throws Exception
    {
        afterARebuild(true, false, heard ->
        {
            assertFalse(said(heard, "autosetup.log.setupEditNotApplied"),
                "a door carrying no edit was told an edit could not be applied.  Heard: " + heard);

            assertFalse(declined(),
                "a close that edited nothing cost the session its exit capture, which is the whole of"
                + " what OPV-C5 corrected");
        });
    }

    /** With nothing running, the same call neither complains nor records; the control for the two claims above. */
    @Test
    public void testAnOrdinaryRebuildRecordsNothing() throws Exception
    {
        afterARebuild(false, true, heard ->
        {
            assertFalse(said(heard, "autosetup.log.setupEditNotApplied"),
                "an ordinary rebuild, with nothing running, reported that the edit could not be applied."
                + "  Heard: " + heard);

            assertFalse(declined(), "and it recorded a decline that never happened");
        });
    }

    /** What a claim asks of the log and the window after a rebuild. */
    private interface AfterARebuild
    {
        void check(List<String> heard) throws Exception;
    }

    /** Rebuilds from the setup with the railway busy or not, for an edit or for none, and leaves no trace of it after. */
    private static void afterARebuild(boolean busy, boolean carriesAnEdit, AfterARebuild claim) throws Exception
    {
        final List<String> heard = new CopyOnWriteArrayList<>();
        final Logger log = Logger.getLogger(MarklinControlStation.class.getName());
        final Handler ear = LogTap.everyMessageInto(heard);

        log.addHandler(ear);

        busy(busy);

        try
        {
            Components.run(() -> ui.rebuildRunningLayoutFromSetup(carriesAnEdit, null));

            Components.drain(3);

            claim.check(heard);
        }
        finally
        {
            busy(false);
            forget();
            log.removeHandler(ear);
        }
    }

    /** Edits the setup and rebuilds the railway from it, as a gesture on the diagram's menu does. */
    private static void rebuildAfter(Components.Action edit) throws Exception
    {
        Components.run(() ->
        {
            edit.run();

            ui.rebuildRunningLayoutFromSetup(false, null);
        });

        Components.drain(3);
    }

    /**
     * A claim while the setup cannot be built, LINK unpaired and a rebuild asked for; after it the link is paired again
     * and the railway rebuilt, with whatever the claim puts back.
     */
    private static void whileTheLinkIsUnpaired(Components.Action claim, Components.Action putBack) throws Exception
    {
        final TileKey partner = session.getStore().getPortalPartner(LINK);

        assertNotNull(partner, "precondition: the link at 1 - Main:12,1 is not paired on the snapshot");

        try
        {
            rebuildAfter(() -> session.unpairPortal(LINK));

            claim.run();
        }
        finally
        {
            rebuildAfter(() ->
            {
                session.pairPortals(LINK, partner);

                putBack.run();
            });
        }
    }

    /** Makes `isAutonomyBusy()` answer as asked, through `stagingFlowActive`, a plain flag the predicate also reads. */
    private static void busy(boolean running) throws Exception
    {
        Reflect.setRun(ui, "stagingFlowActive", running);
    }

    /** Whether a decline has been recorded against the exit save. */
    private static boolean declined() throws Exception
    {
        return (Boolean) Reflect.getRun(ui, "setupEditDeclinedDuringRun");
    }

    /** Clears that record, so one claim cannot decide the next. */
    private static void forget() throws Exception
    {
        // Through the one door the flag is set by, so the track diagram's notice is cleared with it
        Components.run(() -> ui.setupNewerThanTheRailway(false));
    }

    /**
     * Whether the lines heard include the sentence a message key produces, matched on its text since `logf` formats
     * first.
     */
    private static boolean said(List<String> heard, String key)
    {
        String sentence = I18n.t(key);

        // The first clause only: the sentence carries no arguments here but may gain some.
        String enough = sentence.length() > 40 ? sentence.substring(0, 40) : sentence;

        for (String line : heard)
        {
            if (line != null && line.contains(enough)) return true;
        }

        return false;
    }

    /**
     * A setup edit whose load is declined (a link unpaired) puts nothing back and records nothing over the railway it
     * did not replace.
     *
     * MUTATION: put the trains back whatever the load did, and this fails.
     */
    @Test
    public void testALoadDeclinedForAProblemPutsNothingBack() throws Exception
    {
        final Layout railway = model.getAutoLayout();

        final String copy = "BottomMainPost (northbound, reverse)";

        assertNotNull(railway.getPoint(copy), "precondition: the snapshot's railway has no " + copy);

        final String train = model.getLocList().get(0);

        assertTrue(Components.onTheEventThread(() -> railway.moveLocomotive(train, copy, false, true)),
            "precondition: " + train + " was not stood on " + copy);

        whileTheLinkIsUnpaired(() ->
        {
            assertSame(model.getAutoLayout(), railway, "precondition: the load was not declined, so this is not the case");

            assertTrue(stands(train, railway), train + " was taken off the railway a declined load left as it"
                + " was (RSA18-A1)");

            // AND THE OTHER DOOR THAT PUTS THE TRAINS BACK AFTER A LOAD (`carryTheTrainsAcross`), its load declined too
            Components.run(() -> ((AutonomyConfigurationsPanel.Main) ui).carryTheTrainsAcross(() -> { }));

            Components.drain(3);

            assertTrue(stands(train, railway), train + " was taken off the railway by carryTheTrainsAcross, whose load left"
                + " it as it was (RSA18-A1)");
        }, () -> { });
    }

    private static boolean stands(String train, Layout railway)
    {
        for (Point point : railway.getPoints())
        {
            if (point.getCurrentLocomotive() != null && train.equals(point.getCurrentLocomotive().getName())) return true;
        }

        return false;
    }

    /**
     * A train the rebuild records where it stands (its turning taken away, no copy facing its way) is drawn there.
     *
     * MUTATION: leave the diagram untold after the record, and this fails.
     */
    @Test
    public void testATrainRecordedByTheRebuildIsDrawnWhereItStands() throws Exception
    {
        final TileKey square = new TileKey("1 - Main", 20, 13);

        final Layout railway = model.getAutoLayout();

        final String turned = "BottomMainB (eastbound, reverse)";

        assertNotNull(railway.getPoint(turned), "precondition: the snapshot's railway has no " + turned);

        final Object mayTurn = session.stations().getPointProperty(square, AutonomyBuilder.CAN_REVERSE);
        final Object mustTurn = session.stations().getPointProperty(square, AutonomyBuilder.MUST_REVERSE);

        final String train = model.getLocList().get(0);

        final DiagramMonitorDriver driver = ui.getDiagramMonitorDriver();

        assertTrue(Components.onTheEventThread(() ->
        {
            driver.bind(session);
            driver.setEnabled(true);
            driver.start();

            return railway.moveLocomotive(train, turned, false, true);
        }), "precondition: " + train + " was not stood on " + turned);

        try
        {
            // TRAINS NEVER CHANGE DIRECTION HERE, and the rebuild the diagram's menu makes
            rebuildAfter(() ->
            {
                session.stations().setPointProperty(square, AutonomyBuilder.CAN_REVERSE, null);
                session.stations().setPointProperty(square, AutonomyBuilder.MUST_REVERSE, null);
            });

            assertEquals(session.trains().getLocomotiveNameAt(square), train, "precondition: " + train + " is not recorded on"
                + " BottomMainB, where it stands: " + session.trains().trainsOnNoPoint());

            assertTrue(Components.waitFor(() ->
            {
                TileOverlay drawn = drawnAt(square);

                return drawn != null && drawn.isParked();
            }, 5000), train + ", recorded by the rebuild on BottomMainB where no copy faces its way, is drawn nowhere"
                + " (RSA18-C1): " + drawnAt(square));
        }
        finally
        {
            rebuildAfter(() ->
            {
                session.stations().setPointProperty(square, AutonomyBuilder.CAN_REVERSE, mayTurn);
                session.stations().setPointProperty(square, AutonomyBuilder.MUST_REVERSE, mustTurn);
            });
        }
    }

    private static TileOverlay drawnAt(TileKey square)
    {
        return Components.onTheEventThread(() -> ui.getDiagramTileRegistry().overlayAt(square));
    }

    /**
     * An edit made while the setup cannot be built survives the next fold of the railway built before it: nothing
     * marked the setup newer, so the editor, Export, New Configuration and the exit wrote the railway's settings over
     * it.
     *
     * MUTATION: leave the setup unmarked when the load is declined, and this fails.
     */
    @Test
    public void testAnEditWhileTheLoadIsDeclinedSurvivesTheFold() throws Exception
    {
        final TileKey station = new TileKey("1 - Main", 22, 6);

        final Layout railway = model.getAutoLayout();

        final Object lengthWas = session.stations().getPointProperty(station, "maxTrainLength");

        final String tableWas = session.fold().getGlobal("timetable");

        final int railwayEntriesWas = railway.getTimetable().size();

        whileTheLinkIsUnpaired(() ->
        {
            assertSame(model.getAutoLayout(), railway, "precondition: the load was not declined, so this is not the case");

            // THE RUN'S RESULT, on the railway alone: a train moved, and a setting the Auto tab writes to the railway
            final String train = model.getLocList().get(0);

            String to = null;

            for (Point point : railway.getPoints())
            {
                if (to == null && point.isDestination() && point.getCurrentLocomotive() == null && point.getSquare() != null
                    && !"1 - Main:22,6".equals(point.getSquare()))
                {
                    to = point.getName();
                }
            }

            assertNotNull(to, "precondition: no free station on the railway");

            final String toName = to;
            final String toSquare = railway.getPoint(to).getSquare();
            final int delayWas = railway.getMaxDelay();

            assertTrue(Components.onTheEventThread(() ->
            {
                railway.setMaxDelay(delayWas + 3);

                return railway.moveLocomotive(train, toName, false, true);
            }), "precondition: " + train + " was not moved to " + toName);

            // AND AN ENTRY THE RUN CAPTURED, on the railway alone
            final int entries = captureAnEntry(railway);

            // AN EDIT WHILE IT WAITS, and the fold every door makes (the editor's opening and closing, Export, the exit)
            assertEquals(String.valueOf(Components.<Object>onTheEventThread(() ->
            {
                session.stations().setPointProperty(station, "maxTrainLength", 9);

                Object set = session.stations().getPointProperty(station, "maxTrainLength");

                ((AutonomyLifecycle.Main) ui).captureRunningLayout();

                return set;
            })), "9", "precondition: the edit was not made");

            Components.drain(3);

            assertEquals(String.valueOf(session.stations().getPointProperty(station, "maxTrainLength")), "9", "the fold of the"
                + " railway built before the edit took the edit away (RSA19-B1)");

            // AND KEPT WHAT THE RAILWAY OWNS: where the run left the train, and the settings it holds
            assertEquals(session.trains().getLocomotiveNameAt(AutonomyCompanionStore.parseTileKey(
                toSquare)), train, "the fold while the setup is newer wrote nothing of where the run left " + train
                + " (RSA20-A1)");

            assertEquals(session.fold().getGlobal("maxDelay"), String.valueOf(delayWas + 3), "the fold while the setup is newer"
                + " wrote nothing of the railway's settings (RSA20-A1)");

            assertEquals(entriesInTheSetup(), entries, "the fold while the setup is newer wrote nothing of the timetable"
                + " the run captured (RSA20-A1, RSA21-C3)");

            // AND THE EXIT'S OWN FOLD, the setup still newer: another setting moved on the railway
            Components.run(() ->
            {
                railway.setMaxDelay(delayWas + 4);

                ui.saveState(false, true);
            });

            Components.drain(3);

            assertEquals(session.fold().getGlobal("maxDelay"), String.valueOf(delayWas + 4), "the exit's fold while the setup is"
                + " newer wrote nothing of the railway's settings (RSA20-A1)");

            assertEquals(String.valueOf(session.stations().getPointProperty(station, "maxTrainLength")), "9", "the exit's fold took"
                + " the edit away (RSA19-B1)");
        }, () ->
        {
            while (railway.getTimetable().size() > railwayEntriesWas)
            {
                railway.getTimetable().remove(railway.getTimetable().size() - 1);
            }

            putTheSettingBack("timetable", tableWas);

            session.stations().setPointProperty(station, "maxTrainLength", lengthWas);
        });
    }

    /**
     * A rebuild from the setup, as every gesture on the diagram's menu makes, keeps the railway's settings and
     * timetable that the Auto tab and a run wrote and had not been folded.
     *
     * MUTATION: rebuild without folding the railway's settings first, or fold them without the timetable, and this
     * fails.
     */
    @Test
    public void testARebuildKeepsTheRailwaysSettings() throws Exception
    {
        final Layout railway = model.getAutoLayout();

        final int delayWas = railway.getMaxDelay();

        final String tableWas = session.fold().getGlobal("timetable");

        // AN ENTRY A RUN CAPTURED, on the railway alone
        final int entries = captureAnEntry(railway);

        // AS THE AUTO TAB DOES: on the railway
        rebuildAfter(() -> railway.setMaxDelay(delayWas + 2));

        try
        {
            assertTrue(model.getAutoLayout() != railway, "precondition: the railway was not rebuilt");

            assertEquals(model.getAutoLayout().getMaxDelay(), delayWas + 2, "the rebuild from the setup threw away the"
                + " maximum delay set on the railway (RSA20-B1)");

            assertEquals(model.getAutoLayout().getTimetable().size(), entries, "the rebuild from the setup threw away the"
                + " timetable entry the run captured (RSA20-B1, RSA21-C3)");

            assertEquals(entriesInTheSetup(), entries, "the rebuild did not fold the timetable entry the run captured into"
                + " the setup (RSA20-B1, RSA21-C3)");
        }
        finally
        {
            rebuildAfter(() ->
            {
                model.getAutoLayout().setMaxDelay(delayWas);

                model.getAutoLayout().getTimetable().clear();

                putTheSettingBack("timetable", tableWas);
            });
        }
    }

    /**
     * A setting the railway turned off is off after a rebuild from the setup: the sequential flag is written only while
     * on, so comparing with the railway as built found no key.
     *
     * MUTATION: fold only the keys the railway writes now, and this fails.
     */
    @Test
    public void testARebuildKeepsASettingTheRailwayTurnedOff() throws Exception
    {
        final String key = "timetableSequential";
        final String was = session.fold().getGlobal(key);

        try
        {
            // BUILT WITH IT ON
            rebuildAfter(() -> session.fold().setGlobal(key, true));

            final Layout railway = model.getAutoLayout();

            assertTrue(RailwayFold.globalsOf(
                new JSONObject(railway.toJSON())).optBoolean(key), "precondition: the railway was not built"
                + " sequential");

            // TURNED OFF ON THE RAILWAY, and a gesture on the diagram's menu rebuilds
            rebuildAfter(() -> railway.setTimetableSequential(false));

            assertTrue(model.getAutoLayout() != railway, "precondition: the railway was not rebuilt");
            assertFalse(RailwayFold.globalsOf(new JSONObject(model.getAutoLayout()
                .toJSON())).has(key), "the sequential flag, turned off on the railway, is back on after a rebuild from the setup");
            assertEquals(session.fold().getGlobal(key), null, "the setup still has the sequential flag on after a rebuild that"
                + " folded the railway's settings");
        }
        finally
        {
            rebuildAfter(() -> putTheSettingBack(key, was));
        }
    }

    /**
     * Atomic routes the load turned on itself (a train with no length) are not folded into the setup as though the
     * operator had chosen them (MT-470).
     *
     * MUTATION: leave the railway's settings as built without the value the load forced, and this fails.
     */
    @Test
    public void testTheLoadsOwnAtomicRoutesAreNotFolded() throws Exception
    {
        final String atomicWas = session.fold().getGlobal("atomicRoutes");

        // A TRAIN WITH NO LENGTH, which is what makes the load turn them on
        String standing = null;

        for (Point point : model.getAutoLayout().getPoints())
        {
            if (standing == null && point.getCurrentLocomotive() != null) standing = point.getCurrentLocomotive().getName();
        }

        assertNotNull(standing, "precondition: no train stands on the railway");

        final Locomotive shortened = model.getLocByName(standing);

        final Integer lengthWas = shortened.getTrainLength();

        try
        {
            shortened.setTrainLength(0);

            rebuildAfter(() -> session.fold().setGlobal("atomicRoutes", false));

            final Layout railway = model.getAutoLayout();

            assertTrue(railway.isAtomicRoutes(), "precondition: the load did not turn atomic routes on for "
                + shortened.getName() + ", which has no length");

            // A GESTURE ON THE DIAGRAM'S MENU, nobody touching atomic routes
            rebuildAfter(() -> { });

            assertTrue(model.getAutoLayout() != railway, "precondition: the railway was not rebuilt");

            assertEquals(session.fold().getGlobal("atomicRoutes"), "false", "the rebuild folded the atomic routes the load turned"
                + " on itself into the setup, as though the operator had chosen them (RSA21-C1, MT-470)");
        }
        finally
        {
            shortened.setTrainLength(lengthWas);

            rebuildAfter(() -> putTheSettingBack("atomicRoutes", atomicWas));
        }
    }

    /** A timetable entry on the railway alone, as a run's capture adds one; returns how many entries it then has. */
    private static int captureAnEntry(final Layout railway) throws Exception
    {
        Locomotive loc = null;

        List<Edge> path = null;

        for (Point point : railway.getPoints())
        {
            if (path != null || point.getCurrentLocomotive() == null) continue;

            List<List<Edge>> paths =
                railway.getPossiblePaths(point.getCurrentLocomotive(), false);

            if (paths != null && !paths.isEmpty())
            {
                loc = point.getCurrentLocomotive();
                path = paths.get(0);
            }
        }

        assertNotNull(path, "precondition: no train on the railway has a path to capture");

        final TimetablePath entry = new TimetablePath(loc, path, 0L);

        Components.run(() -> railway.getTimetable().add(entry));

        return railway.getTimetable().size();
    }

    /** How many timetable entries the setup holds. */
    private static int entriesInTheSetup()
    {
        String stored = session.fold().getGlobal("timetable");

        return stored == null ? 0 : new JSONArray(stored).length();
    }

    /** Puts one of the setup's settings back as `getGlobal` gave it (null for none), and saves it. */
    private static void putTheSettingBack(String key, String was) throws IOException
    {
        JSONObject globals = session.getStore().getConfiguration(session.getStore().getActiveConfiguration())
            .optJSONObject("globals");

        if (globals == null) return;

        if (was == null) globals.remove(key);
        else globals.put(key, new JSONTokener(was).nextValue());

        session.saveWithoutReconciling();
    }

    /**
     * The track diagram says briefly when the setup has changes the railway has not taken: a link unpaired leaves the
     * setup unable to build.  The line goes again once a load takes the change.
     *
     * MUTATION: set the flag without telling the strip, or leave the strip's line hidden, and this fails.
     */
    @Test
    public void testTheDiagramSaysWhenTheSetupIsNotApplied() throws Exception
    {
        final AutonomyOverlayToggle strip = MainWindow.part(ui, "autonomyOverlayToggle");

        assertNotNull(strip, "precondition: the window has no strip above the track diagram");

        forget();

        assertFalse(strip.isSetupWaitingShown(), "precondition: the strip says the setup is not applied before anything"
            + " was changed");

        whileTheLinkIsUnpaired(() ->
        {
            assertTrue(declined(), "precondition: the rebuild was not declined");

            assertTrue(strip.isSetupWaitingShown(), "the track diagram does not say the setup has changes the railway has"
                + " not taken, while the last railway that built stays loaded");
        }, () -> { });

        assertFalse(strip.isSetupWaitingShown(), "the track diagram still says the setup is not applied after a load took"
            + " the change");
    }

    /**
     * The timetable's four doors ask whether anything runs again after their question, which can stay open as long as
     * the operator likes (OB-260): a run begun behind the question and then a Yes, or a delay typed, changes nothing
     * and the refusal is said.  Busy is the staging flag, as everywhere in this class.
     *
     * MUTATION: take the second question out of any of the four doors, and this fails.
     */
    @Test
    public void testTheTimetableDoorsAskAgainAfterTheirQuestion() throws Exception
    {
        final Layout railway = ui.getModel().getAutoLayout();

        // ITS OWN THREE ENTRIES, a one-edge path each: what the claims before this one leave of the snapshot's
        // timetable is theirs to decide
        final List<TimetablePath> was = new ArrayList<>(railway.getTimetable());

        assertFalse(railway.getEdges().isEmpty(), "precondition: the railway has no edges to make a timetable from");

        final Edge edge = railway.getEdges().iterator().next();

        final Locomotive train = model.getLocByName(model.getLocList().get(0));

        final List<TimetablePath> before = new ArrayList<>();

        for (int i = 0; i < 3; i++)
        {
            before.add(new TimetablePath(train, Arrays.asList(edge), 0));
        }

        railway.setTimetable(before);

        final String refusal = I18n.t("ui.main.errorNoEditsWhileRunning");

        try
        {
            // RESTART: every entry run, so the reset has something to do and asks
            for (TimetablePath entry : before) entry.setExecutionTime(1000);

            assertEquals(yesOnceARunBegins(() -> ui.timetableTab().restartTimetable()), refusal, "Restart Timetable did not refuse a"
                + " Yes given after a run began behind its question (RSA48-C1)");

            for (TimetablePath entry : before)
            {
                assertEquals(entry.getExecutionTime(), 1000L, "Restart Timetable set back an entry under a run begun"
                    + " behind its question (RSA48-C1)");
            }

            // CLEAR
            assertEquals(yesOnceARunBegins(() -> ui.timetableTab().clearTimetable()), refusal, "Clear Timetable did not refuse a Yes"
                + " given after a run began behind its question (RSA48-C1)");

            assertTheSame(railway.getTimetable(), before, "Clear Timetable emptied the timetable under a run begun behind"
                + " its question (RSA48-C1)");

            // DELETE ENTRY, at the first row of the Auto tab's timetable
            final JTable table = MainWindow.part(ui, "timetable");

            assertTrue(Components.waitFor(() ->
            {
                if (Components.onTheEventThread(table::getRowCount) > 0) return true;

                // As a path's start and end do
                Components.run(() -> Reflect.call(TimetableTab.class, ui.timetableTab(), "repaintTimetable"));

                return false;
            }, 10000), "precondition: the timetable's table shows no rows");

            final MouseEvent onTheFirstRow = new MouseEvent(table,
                MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 2, table.getRowHeight() / 2, 1,
                false);

            assertEquals(yesOnceARunBegins(() -> ui.timetableTab().deleteTimetableEntry(onTheFirstRow)), refusal, "Delete Entry did not"
                + " refuse a Yes given after a run began behind its question (OB-260, RSA48-C2)");

            // ITS REMOVE RUNS ON A WORKER: given the time to, had it been sent
            Thread.sleep(1000);

            assertTheSame(railway.getTimetable(), before, "Delete Entry removed an entry under a run begun behind its"
                + " question (OB-260, RSA48-C2)");

            // CHANGE DELAY, at the first row: a delay typed once a run has begun behind its question is not written
            final long delayWas = before.get(0).getSecondsToNext();

            assertEquals(onceARunBegins(() -> ui.timetableTab().updateTimetableDelay(onTheFirstRow), Answering.type("7")),
                refusal, "Change Delay did not refuse a delay typed after a run began behind its question (RSA49-C2)");

            assertEquals(before.get(0).getSecondsToNext(), delayWas, "Change Delay wrote a delay into an entry under a run"
                + " begun behind its question (RSA49-C2)");
        }
        finally
        {
            busy(false);

            railway.setTimetable(was);
        }
    }

    /**
     * Opens a door on the event thread, answers its first question Yes once the railway is made busy behind it, and
     * returns the message after.
     */
    private static String yesOnceARunBegins(Runnable door) throws Exception
    {
        return onceARunBegins(door, Answering.press(Questions.YES));
    }

    /** The same with the answer given: Yes, or something typed. */
    private static String onceARunBegins(Runnable door, Answering.Answer answer) throws Exception
    {
        final boolean[] begun = new boolean[1];

        try (Answering answering = Answering.start(message ->
        {
            // The refusal: read and dismissed
            if (begun[0]) return null;

            begun[0] = true;
            Components.run(() -> busy(true));

            return answer;
        }))
        {
            SwingUtilities.invokeLater(door);

            assertTrue(answering.awaitAsked(1, 10000), "precondition: the door asked nothing");

            answering.awaitAsked(2, 5000);
            Questions.awaitAnswered();

            return answering.asked().size() < 2 ? null : answering.asked().get(1);
        }
        finally
        {
            busy(false);
        }
    }

    /** That the timetable holds exactly these entries, the same objects in the same order. */
    private static void assertTheSame(List<?> now, List<?> was, String message)
    {
        assertEquals(now.size(), was.size(), message);

        for (int i = 0; i < was.size(); i++) assertSame(now.get(i), was.get(i), message);
    }

    /**
     * A refusal from a menu item is owned by the main window, though the menu has closed by the time it is said
     * (MT-703).
     *
     * MUTATION: say the refusal over the item again, and this fails.
     */
    @Test
    public void testARefusalFromAClosedMenuIsOwnedByTheMainWindow() throws Exception
    {
        final Layout railway = ui.getModel().getAutoLayout();

        assertNotNull(railway, "precondition: no running layout to be running");

        final Object was = Reflect.get(Layout.class, railway, "running");

        try
        {
            Reflect.set(Layout.class, railway, "running", true);

            for (String item : new String[] {"syncFullLocStateMenuItem", "addLocomotiveMenuItem"})
            {
                Window owner = ownerOfTheMessageAfter(MainWindow.part(ui, item));

                assertSame(owner, ui, item + "'s refusal while trains run is owned by " + owner + ", not the main"
                    + " window: it opens under an always-on-top main window");
            }
        }
        finally
        {
            Reflect.set(Layout.class, railway, "running", was);
        }
    }

    /**
     * The windows the main window opens follow its always-on-top setting whenever it changes (MT-703).
     *
     * MUTATION: let the windows copy the setting once again, and this fails.
     */
    @Test
    public void testAWindowTheMainWindowOpensFollowsItsAlwaysOnTop() throws Exception
    {
        final boolean was = ui.isAlwaysOnTop();

        Components.run(() ->
        {
            ui.setAlwaysOnTop(false);

            ui.openAddLocomotive();
        });

        final Window child = SettingsWindow.awaited();

        assertNotNull(child, "precondition: Add Locomotive did not open");

        try
        {
            assertFalse(child.isAlwaysOnTop(), "precondition: the window did not copy the main window's setting");

            Components.run(() -> ui.setAlwaysOnTop(true));

            assertTrue(child.isAlwaysOnTop(), "the main window went on top and a window it opened stayed below it -"
                + " with Always on Top it, and every dialog it owns, opens under the main window");

            Components.run(() -> ui.setAlwaysOnTop(false));

            assertFalse(child.isAlwaysOnTop(), "the main window gave way - Always on Top switched off, or an editor"
                + " opened - and a window it opened stayed on top");
        }
        finally
        {
            Components.run(() ->
            {
                child.dispose();

                ui.setAlwaysOnTop(was);
            });
        }
    }

    /** Presses an item, reads the owner of the message it shows, and dismisses it. */
    private static Window ownerOfTheMessageAfter(JMenuItem item) throws Exception
    {
        try (Answering answering = Answering.start(message -> null))
        {
            Components.press(item);

            Window owner = Questions.onlyQuestion(answering, "precondition: the door said nothing").owner;

            Questions.awaitAnswered();

            return owner;
        }
    }

    /**
     * The Locomotive Settings window's Save says what went wrong over the window itself, which the locomotive
     * database's refresh does not replace (MT-703: an error said over a clicked tile was ownerless once the refresh took
     * the tile out of its window).  Read off the source, because only a failure of the database reaches that error.
     *
     * MUTATION: have Save hand `writeNameAndAddress` another component than the window (`main`, say), and this fails.
     */
    @Test
    public void testAnAddressEditsErrorIsOwnedByTheWindowItWasClickedIn() throws Exception
    {
        final String save = SourceOf.declaration("\n    boolean write()\n").replaceAll("//[^\n]*", "")
            .replaceAll("\\s+", "");

        assertTrue(save.contains("writeNameAndAddress(this,loc,"), "Save no longer says what went wrong over the window"
            + " it was pressed in - an error said over another owner can hide under an always-on-top main window");

        final String body = SourceOf.declaration("    boolean writeNameAndAddress(Component source, Locomotive l,")
            .replaceAll("//[^\n]*", "");

        final String after = body.substring(body.indexOf("refreshAfterEdit(")).replaceAll("\\s+", "");

        assertTrue(after.contains("showMessageDialog(source,"), "precondition: no message after the database's refresh is"
            + " said over the window that asked");
    }
}
