package regression;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.event.MenuListener;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.RunControl;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.SessionImport;
import org.traincontrol.automationui.TileAnnotation.ToolMark;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.Route;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyConfigurationsPanel;
import org.traincontrol.gui.autonomy.CoveredTrackView;
import org.traincontrol.gui.autonomy.TimetableTab;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import org.traincontrol.util.Util;
import support.AccessoryCommands;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.DiskState;
import support.EditorWindow;
import support.LayoutSandbox;
import support.LogTap;
import support.MainWindow;
import support.Menus;
import support.PopupShape;
import support.Questions;
import support.Reflect;
import support.SandboxedWindow;
import support.Settle;
import support.SetupImport;
import support.StandingTrain;
import support.StationDoors;
import support.Trips;
import support.TurnsOwed;

/**
 * The Autonomy menu's Import, driven as Adam drives it, on a sandbox copy of his railway with his own 2.7.4c file.
 *
 * The door is `AutonomyConfigurationsPanel.importConfiguration`, answered from a thread of its own, as he would answer it.
 * What each import then says, logs and leaves in the setup is what MT-491 and MT-298 ask him to read.
 *
 * @author Adam
 */
public class testTheImportDoorReadsAnOldFile
{
    /** His 2.7.4c file, the one MT-491 and MT-298 hand him. */
    private static final File MT491 = new File("test/autonomy_formats/autonomy-2.7.4c.json");
    private static final File MT298 = MT491;

    /** Lowers what a claim marked on the run, and ends the train it sent. */
    private static void leaveItAtRest(TrainControlUI ui) throws Exception
    {
        for (Thread sent : Thread.getAllStackTraces().keySet())
        {
            if ("dispatched by the claim".equals(sent.getName())) sent.interrupt();
        }

        autonomyIsBusy(ui, false);
        anEditIsDeclined(ui, false);
    }

    /** Marks autonomy busy with nothing moving, as Return Home's planning leaves it; nothing without a window. */
    private static void autonomyIsBusy(TrainControlUI ui, boolean busy) throws Exception
    {
        if (ui != null) Reflect.setRun(ui, "stagingFlowActive", busy);
    }

    /** Marks an edit as declined during a run and waiting for its rebuild; nothing without a window. */
    private static void anEditIsDeclined(TrainControlUI ui, boolean declined) throws Exception
    {
        if (ui != null) Reflect.setRun(ui, "setupEditDeclinedDuringRun", declined);
    }

    private static boolean anEditIsDeclined(TrainControlUI ui) throws Exception
    {
        return (Boolean) Reflect.getRun(ui, "setupEditDeclinedDuringRun");
    }

    /** The railway's first point that is so, or null. */
    private static Point firstPoint(Layout railway, Predicate<Point> which)
    {
        return railway.getPoints().stream().filter(which).findFirst().orElse(null);
    }

    /** The train this configuration has on the square, or null. */
    private static String trainOn(AutonomySession session, String configuration, TileKey square)
    {
        return trainOn(session.getStore().getConfiguration(configuration), square);
    }

    private static String trainOn(JSONObject configuration, TileKey square)
    {
        JSONObject extras = configuration.getJSONObject("points").optJSONObject(square.toString());

        return extras == null || !extras.has(AutonomyBuilder.LOCOMOTIVE) ? null
            : extras.getJSONObject(AutonomyBuilder.LOCOMOTIVE).optString("name");
    }

    /**
     * An old autonomy.json imported into a new configuration: the message says it placed his four trains (MT-491), the
     * log says the 176 pieces of one-way track were left as the diagram has them (MT-501), ParkingTrack7 arrives as a
     * station trains can stop at but autonomy does not choose (MT-502), Load Autonomy is as it was (MT-582), and the
     * configuration in use is untouched.
     *
     * MUTATION: import into the configuration in use, untick Load Autonomy, carry the old file's directions, or place
     * the trains facing a guessed way, and this fails.
     */
    @Test
    public void testAnOldFileFromTheMenuGoesIntoANewConfiguration() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        // His own preference: put back whatever the import does to it.
        String loadAutonomyWas = TrainControlUI.getPrefs().get(Preference.LOAD_AUTONOMY.key, null);

        SandboxedWindow.with("live-snapshot", LayoutSandbox::withoutTheRetiredSimulate, ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            assertNotNull(session, "precondition: the frozen railway opened no autonomy setup");

            String inUse = session.getStore().getActiveConfiguration();

            assertNotNull(inUse, "precondition: the frozen railway has no configuration in use");

            String inUseBefore = session.getStore().getConfiguration(inUse).toString();
            String directionsBefore = directionsHeld(session);

            // Read as found: an untick on a machine where it is already off would pass.  Put back when the claim ends.
            TrainControlUI.getPrefs().putBoolean(Preference.LOAD_AUTONOMY.key, true);

            List<String> said = SetupImport.importFromTheMenu(ui, MT491, "MT-491 import");

            session = ui.getAutonomySession();

            assertTrue(session.getStore().getConfigurationNames().contains("MT-491 import"), "the import made no"
                + " configuration of the name given at the prompt: " + session.getStore().getConfigurationNames());

            assertEquals(session.getStore().getActiveConfiguration(), inUse, "the import switched away from " + inUse
                + ", the configuration in use");

            assertEquals(session.getStore().getConfiguration(inUse).toString(), inUseBefore, "the import wrote into "
                + inUse + ", the configuration in use, where another was named");

            String where = I18n.f("autosetup.ui.infoLegacyImportedNotInUse", "MT-491 import", inUse, whereChosen(inUse));

            assertTrue(said.stream().anyMatch(message -> message.contains(where)), "the import's message does not name the"
                + " configuration its trains went into, or say " + inUse + " is still the one in use (RLA-C1): " + said);

            Integer placed = placedIn(said);

            assertEquals(placed, Integer.valueOf(4), "the import's message does not say it placed his 4 locomotives"
                + " (MT-491): " + said);

            String log = LogTap.logged();

            assertFalse(log.contains(between(I18n.t("autosetup.ui.facingsGuessed"), "{0}")), "the log says trains had the"
                + " way they face chosen for them, where the file says which way all four ran (MT-491): " + log);

            assertFalse(log.contains(Questions.before(I18n.t("autosetup.ui.facingsNotHeld"), "{0}")), "the log says the old file"
                + " ran trains a way the diagram does not let them arrive (MT-491): " + log);

            assertTrue(log.contains(I18n.f("autosetup.ui.directionsNotCarried", 176)), "the log does not say the 176"
                + " pieces of track the old file ran one way were left as the diagram has them (MT-501): " + log);

            assertEquals(directionsHeld(session), directionsBefore, "the import changed the diagram's directions (MT-501)");

            TileKey parking = null;

            for (TileKey key : session.getStore().getNamedTiles())
            {
                if ("ParkingTrack7".equals(session.getStore().getPointName(key))) parking = key;
            }

            assertNotNull(parking, "precondition: no ParkingTrack7 on his railway");

            assertTrue(session.getStore().isStation(parking), "ParkingTrack7 is not a station trains can stop at after the"
                + " import (MT-502)");

            session.getStore().setActiveConfiguration("MT-491 import");

            try
            {
                assertFalse(session.stations().isAutoDestination(parking), "ParkingTrack7, switched off in the old file, can be chosen"
                    + " in full autonomy in the imported configuration (MT-502)");

                assertEquals(session.stations().getPointProperty(parking, AutonomyBuilder.AUTO_DESTINATION),
                    Boolean.FALSE, "the old file's switched-off ParkingTrack7 was not carried as a station autonomy does"
                    + " not choose (MT-502)");

                assertFalse(Boolean.FALSE.equals(session.stations().getPointProperty(parking, "active")), "the old file's switched-off"
                    + " ParkingTrack7 arrived switched off, where it should arrive as one trains can stop at (MT-502)");

                assertEquals(session.trains().placementsAutonomyWillWrite().size(), 4, "the imported configuration does not hold"
                    + " his four trains (MT-491): " + session.trains().placementsAutonomyWillWrite());
            }
            finally
            {
                session.getStore().setActiveConfiguration(inUse);
            }

            assertTrue(TrainControlUI.getPrefs().getBoolean(Preference.LOAD_AUTONOMY.key, false), "the import"
                + " unticked Preferences > Startup > Load Autonomy (MT-582)");

            String loadAutonomy = I18n.t("ui.main.toolbar.loadAutonomy");

            assertFalse(log.contains(loadAutonomy), "the import's log says something about " + loadAutonomy + " (MT-582): "
                + log);
        }, ui ->
        {
            if (loadAutonomyWas == null) TrainControlUI.getPrefs().remove(Preference.LOAD_AUTONOMY.key);
            else TrainControlUI.getPrefs().put(Preference.LOAD_AUTONOMY.key, loadAutonomyWas);
        });
    }

    /**
     * The import's report is its counts and where they went, with what it could not do in a scrolling Details list and
     * in the log, in a popup no wider than about 640 px.
     *
     * MUTATION: put the left-behind lines back into the report's text, and this fails.
     */
    @Test
    public void testTheReportListsWhatItCouldNotDoUnderItsCounts() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            SetupImport.Answerer answerer = SetupImport.pressImport(ui, MT491, "MT-491 report", Collections.emptySet());

            String opening = Questions.before(I18n.t("autosetup.ui.infoLegacyImported"), "{0}");

            PopupShape report = null;

            for (PopupShape shown : answerer.shapes) if (shown.sentence.startsWith(opening)) report = shown;

            assertNotNull(report, "the import showed no report: " + answerer.said);

            assertFalse(report.details.isEmpty(), "the report lists nothing under its counts, where the file left points"
                + " with no sensor: " + report);

            for (String paragraph : report.sentence.split("\n\n"))
            {
                assertTrue(PopupShape.words(paragraph) <= 30, "a paragraph above the list is "
                    + PopupShape.words(paragraph) + " words long: " + report);
            }

            String log = LogTap.logged();

            for (String line : report.details)
            {
                assertFalse(report.sentence.contains(line), "a listed line is in the report's text too: " + line);

                assertTrue(log.contains(line.replace('\u00A0', ' ')), "a line of the Details list is not in the log: "
                    + line);
            }

            assertTrue(report.width <= PopupShape.MAX_WIDTH, "the report is " + report.width + " px wide: " + report);
        });
    }

    /**
     * A second import of the same file into the same configuration keeps a change made by hand between the two: it
     * fills what is missing and does not replace what is there (MT-298).  The change is a station's maximum train
     * length.
     *
     * MUTATION: have the second import overwrite what is there, and this fails.
     */
    @Test
    public void testASecondImportFromTheMenuKeepsAHandMadeChange() throws Exception
    {
        assertTrue(MT298.isFile(), "precondition: the MT-298 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = session.getStore().getActiveConfiguration();

            final int logFrom = LogTap.logged().length();
            final int entryFrom = LogTap.loggedEntries().size();

            List<String> first = SetupImport.importFromTheMenu(ui, MT298, "MT-298 import");

            session = ui.getAutonomySession();

            assertTrue(session.getStore().getConfigurationNames().contains("MT-298 import"), "precondition: the first"
                + " import did not go into its own configuration");

            final AutonomySession choosing = session;

            Components.run(() ->
            {
                choosing.getStore().setActiveConfiguration("MT-298 import");
                choosing.rebuild();
            });

            TileKey named = null;

            for (TileKey square : session.getReducer().getPoints().keySet())
            {
                String station = session.getStore().getPointName(square);

                if (station != null && !station.trim().isEmpty() && session.getStore().isStation(square)
                    && maxOf(session, square) > 0)
                {
                    named = square;

                    break;
                }
            }

            if (named == null) throw new AssertionError("the import gave no named station a maximum on this diagram");

            final TileKey changed = named;
            final int corrected = maxOf(session, changed) + 3;
            final AutonomySession editing = session;

            Components.run(() ->
            {
                editing.stations().setPointProperty(changed, "maxTrainLength", corrected);
                editing.getStore().setActiveConfiguration(inUse);
                editing.rebuild();
            });

            List<String> said = SetupImport.importFromTheMenu(ui, MT298, "MT-298 import");

            // The whole question is compared, since `said` holds whole dialogs.
            assertTrue(said.contains(I18n.f("autosetup.ui.confirmImportFillsGaps", "MT-298 import")), "importing an old"
                + " file into a configuration of that name did not ask whether to fill in what it does not have"
                + " (RLA3-B1): " + said);

            assertFalse(said.contains(I18n.f("autosetup.ui.confirmImportOverwrites", "MT-298 import")), "importing an old"
                + " file into a configuration of that name asked to replace it, and then filled gaps: " + said);

            // Squares are counted once in {4} however many old points stand on them; the ones that shared a square are
            // said again.
            String imported = "autosetup.ui.infoLegacyImported", shared = "autosetup.ui.importSharedSquares";

            Integer namedThen = numberIn(first, imported, 0), hadThen = numberIn(first, imported, 4);
            Integer namedNow = numberIn(said, imported, 0), hadNow = numberIn(said, imported, 4);

            assertNotNull(namedThen, "precondition: the first import's message is not the import's: " + first);
            assertNotNull(namedNow, "precondition: the second import's message is not the import's: " + said);

            int sharedThen = countIn(first, shared) == null ? 0 : countIn(first, shared);
            int sharedNow = countIn(said, shared) == null ? 0 : countIn(said, shared);

            assertTrue(sharedThen > 0, "the first import's message does not say the old points that shared a square (RSA44-C3,"
                + " RSA45-C1): " + first);

            assertTrue(hadThen > 0, "the first import into his named railway says no square already had a name (RSA45-C1): "
                + first);

            assertEquals(namedNow, Integer.valueOf(0), "precondition: the second import named a square: " + said);

            assertEquals(hadNow.intValue(), namedThen + hadThen, "the second import's message says " + hadNow + " squares"
                + " already had a name, where the first met " + (namedThen + hadThen) + " - a square counted once for each"
                + " old point on it (RSA45-C1): " + said);

            assertEquals(sharedNow, sharedThen, "the second import's message does not say again the old points that shared a"
                + " square (RSA45-C1): " + said);

            String log = LogTap.logged().substring(logFrom);

            assertTrue(log.contains(I18n.t("autosetup.ui.importSharedSquaresHeading")), "the log has no heading for the old"
                + " points that shared a square (RSA44-C3): " + log);

            assertEquals(sharedLinesIn(log), sharedThen + sharedNow, "the log does not list each old point the messages say"
                + " shared a square (RSA44-C3): " + log);

            // The log puts its newest entry on top, so each list is one entry put on top whole.
            List<String> entries = LogTap.loggedEntries().subList(entryFrom, LogTap.loggedEntries().size());

            String sharedEntry = lastStartingWith(entries, I18n.t("autosetup.ui.importSharedSquaresHeading"));

            assertNotNull(sharedEntry, "the log has no entry for the old points that shared a square: " + entries);

            assertEquals(sharedEntry.split("\n", -1).length - 1, sharedNow, "the log's entry for the old points that shared"
                + " a square does not hold the " + sharedNow + " its message counts under its heading - an entry each, which"
                + " the log shows above the heading: " + sharedEntry);

            Integer leftNow = countIn(said, "autosetup.ui.leftBehind");

            assertNotNull(leftNow, "precondition: the second import left nothing behind, so its list cannot be read: " + said);

            String leftEntry = lastStartingWith(entries, I18n.t("autosetup.ui.leftBehindHeading"));

            assertNotNull(leftEntry, "the log has no entry for what the import left behind: " + entries);

            assertEquals(leftEntry.split("\n", -1).length - 1, leftNow.intValue(), "the log's entry for what the import"
                + " left behind does not hold the " + leftNow + " its message counts under its heading - an entry each,"
                + " which the log shows above the heading: " + leftEntry);

            session = ui.getAutonomySession();

            session.getStore().setActiveConfiguration("MT-298 import");

            try
            {
                assertEquals(maxOf(session, changed), corrected, "the second import from the menu replaced the maximum set"
                    + " by hand between the two (MT-298): " + said);
            }
            finally
            {
                session.getStore().setActiveConfiguration(inUse);
            }
        });
    }

    /**
     * A second import into a configuration where one of its trains has been moved since does not stand that train on
     * two squares: it stays where it was moved to, and the message says it was not placed.
     *
     * MUTATION: start the one-place check empty again, and this fails.
     */
    @Test
    public void testASecondImportDoesNotStandATrainTwice() throws Exception
    {
        assertTrue(MT298.isFile(), "precondition: the MT-298 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            SetupImport.importFromTheMenu(ui, MT298, "MT-298 import");

            AutonomySession session = ui.getAutonomySession();

            JSONObject points = session.getStore().getConfiguration("MT-298 import").getJSONObject("points");

            String from = null;
            String train = null;

            for (String square : points.keySet())
            {
                JSONObject extras = points.optJSONObject(square);

                if (extras != null && extras.has(AutonomyBuilder.LOCOMOTIVE))
                {
                    from = square;
                    train = extras.getJSONObject(AutonomyBuilder.LOCOMOTIVE).getString("name");

                    break;
                }
            }

            assertNotNull(from, "precondition: the first import placed no train");

            String to = null;

            for (TileKey square : session.getReducer().getPoints().keySet())
            {
                JSONObject extras = points.optJSONObject(square.toString());

                if (!square.toString().equals(from) && session.getStore().isStation(square)
                    && (extras == null || !extras.has(AutonomyBuilder.LOCOMOTIVE)))
                {
                    to = square.toString();

                    break;
                }
            }

            assertNotNull(to, "precondition: no empty station to move " + train + " to");

            Object standing = points.getJSONObject(from).remove(AutonomyBuilder.LOCOMOTIVE);

            if (!points.has(to)) points.put(to, new JSONObject());

            points.getJSONObject(to).put(AutonomyBuilder.LOCOMOTIVE, standing);

            List<String> said = SetupImport.importFromTheMenu(ui, MT298, "MT-298 import");

            session = ui.getAutonomySession();

            points = session.getStore().getConfiguration("MT-298 import").getJSONObject("points");

            List<String> standsOn = new ArrayList<>();

            for (String square : points.keySet())
            {
                JSONObject extras = points.optJSONObject(square);

                if (extras != null && extras.has(AutonomyBuilder.LOCOMOTIVE)
                    && train.equals(extras.getJSONObject(AutonomyBuilder.LOCOMOTIVE).optString("name")))
                {
                    standsOn.add(square);
                }
            }

            assertEquals(standsOn, Collections.singletonList(to), "the second import stood " + train + ", moved from "
                + from + " to " + to + " since the first, on " + standsOn + " - one train in two places, which refuses the"
                + " whole configuration (RLA-B2)");

            String notPlaced = I18n.f("autosetup.ui.infoLegacyAlreadyPlaced",
                WrappingOptionPaneUI.unbroken(train));

            assertTrue(said.stream().anyMatch(message -> message.contains(notPlaced)), "the import did not say it left "
                + train + " where the configuration already has it: " + said);
        });
    }

    /**
     * An old file the import cannot finish reading leaves the setup as it was: no configuration made of it, the one in
     * use still chosen, and nothing saved.
     *
     * MUTATION: save before the file is read to its end, or leave the new configuration chosen on a failure, and this
     * fails.
     */
    @Test
    public void testAFileItCannotReadLeavesTheSetupAsItWas() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        File broken = File.createTempFile("tc-broken-autonomy", ".json");

        final JSONObject file = DiskState.json(MT491);

        file.put("timetable", new JSONObject());

        write(broken, file);

        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            String inUse = session.getStore().getActiveConfiguration();

            assertNotNull(inUse, "precondition: the frozen railway has no configuration in use");

            List<String> said = SetupImport.importFromTheMenu(ui, broken, "MT-491 broken");

            String unreadable = Questions.before(I18n.t("autosetup.ui.errorImportUnreadable"), "{0}");

            assertTrue(said.stream().anyMatch(message -> message.startsWith(unreadable)), "precondition: the import did"
                + " not say the file could not be read: " + said);

            session = ui.getAutonomySession();

            assertFalse(session.getStore().getConfigurationNames().contains("MT-491 broken"), "a file the import could not"
                + " read left a configuration made of it: " + session.getStore().getConfigurationNames());

            assertEquals(session.getStore().getActiveConfiguration(), inUse, "a file the import could not read left its"
                + " configuration chosen, in place of " + inUse + " (RLA-C3, RLU-C1)");

            assertEquals(setupOnDisk(session).optString("activeConfiguration"), inUse, "a file the import could not read"
                + " was saved as the configuration the next start resumes (RLA-C3, RLU-C1)");
        }, ui ->
        {
            if (!broken.delete()) broken.deleteOnExit();
        });
    }

    /**
     * An import while autonomy runs is refused before it asks for anything, whatever it would be imported into, as
     * Delete beside it is (Adam: *"There should be no setup edit possible during a run"*).  The trains are "moving" as
     * a Return Home in progress makes them: the flag the window asks.
     *
     * MUTATION: let an import into another configuration in while autonomy runs, and this fails.
     */
    @Test
    public void testAnImportIsRefusedWhileAutonomyRuns() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = session.getStore().getActiveConfiguration();

            assertNotNull(inUse, "precondition: the frozen railway has no configuration in use");

            final List<String> before = setupNow(session, inUse);

            autonomyIsBusy(ui, true);

            SetupImport.Answerer asked = SetupImport.pressImport(ui, MT491, "MT-491 while running",
                Collections.emptySet());

            session = ui.getAutonomySession();

            assertTrue(asked.said.contains(I18n.t("ui.main.errorNoEditsWhileRunning")), "an old file was imported"
                + " into another configuration while autonomy ran (RSA4-C5), or refused without saying what to do"
                + " instead: " + asked.said);

            assertFalse(asked.chose, "the import asked for a file it then refused, where Delete refuses at once");

            assertTheSetupIs(before, session, inUse, "an import refused changed " + inUse);
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * A bundle imported into the configuration in use, by its name, is refused and changes nothing: it is imported
     * under another name and chosen from there (OB-183).  An old file under that name is not refused (next claim).
     *
     * MUTATION: import into the configuration in use again, or refuse and then ask to replace it anyway, and
     * this fails.
     */
    @Test
    public void testAnImportIntoTheConfigurationInUseIsRefused() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = session.getStore().getActiveConfiguration();

            assertNotNull(inUse, "precondition: the frozen railway has no configuration in use");

            assertEquals(ui.getActiveDiagramConfiguration(), inUse, "precondition: " + inUse + " is not the"
                + " configuration running");

            final List<String> before = setupNow(session, inUse);

            File bundle = File.createTempFile("tc-bundle", ".json");

            bundle.deleteOnExit();

            write(bundle, session.getStore().bundles().exportBundle(inUse));

            List<String> said = SetupImport.importFromTheMenu(ui, bundle, inUse);

            session = ui.getAutonomySession();

            assertTheSetupIs(before, session, inUse, "an import into " + inUse
                + ", the configuration in use, by its name, changed it: " + said);

            String refused = I18n.f("autosetup.ui.errorImportIntoConfigurationInUse", inUse, whereChosen(inUse));

            assertTrue(said.contains(refused), "the door did not say it will not import into the configuration in use,"
                + " and what to do instead: " + said);

            assertFalse(said.contains(I18n.f("autosetup.ui.confirmImportOverwrites", inUse)), "the door refused " + inUse
                + " and then asked to replace it (RLD4-C4): " + said);
        });
    }

    /**
     * An old file imported into the configuration in use, by its name, fills what it does not have and places none of
     * the file's trains: where a train stands is the running railway's to say (OB-183).
     *
     * MUTATION: refuse the name again, place the file's trains on the running railway, leave the capture to the reload,
     * or ask the question any configuration is asked, and this fails.
     */
    @Test
    public void testAnOldFileIntoTheConfigurationInUseLeavesItsTrainsToTheRailway() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", copy ->
            copy.withNoTrains().standing(new TileKey("1 - Main", 20, 12), "75 407 DB", "E", "W"), ui ->
        {
        // One train already standing is "already placed", so the file's four stay off the railway and the moved train
        // is named.
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final Object[] carried = priorityTheFileCarries(session, MT491);

            assertNotNull(carried, "precondition: the MT-491 file gives no named square of his railway a priority");

            final TileKey prioritised = (TileKey) carried[0];
            final AutonomySession clearing = session;

            Components.run(() ->
            {
                clearing.stations().setPointProperty(prioritised, "priority", null);
                ui.getAutonomyViewerPanel().load(inUse, false, false);
            });

            session = ui.getAutonomySession();

            assertEquals(priorityIn(session, inUse, prioritised), null, "precondition: the priority could not be taken out"
                + " of " + inUse);

            final Layout railway = ui.getModel().getAutoLayout();

            final String[] move = moveATrain(ui, session,
                point -> "75 407 DB".equals(point.getCurrentLocomotive().getName()));
            final String moved = move[0];

            Set<String> before = standingIn(session, inUse);

            List<String> said = SetupImport.importFromTheMenu(ui, MT491, inUse);

            session = ui.getAutonomySession();

            Integer placed = placedIn(said);

            assertNotNull(placed, "the old file was not imported into " + inUse + ", the configuration in use: " + said);

            assertEquals(placed, Integer.valueOf(0), "the import placed the file's trains in " + inUse + ", the"
                + " configuration running, where nothing knows where they are: " + said);

            assertEquals(standingIn(session, inUse), before, "the trains " + inUse + " has standing changed with the"
                + " import: " + said);

            TileKey movedTo = session.getStationIndex().squareOf(move[2]);

            assertTrue(moved.equals(trainOn(session, inUse, movedTo)),
                moved + ", moved on the running railway to " + move[2] + " before the import, is not there in "
                    + inUse + " after it - the reload put it back where it set off (RLD2-C3)");

            String notPlaced = Questions.before(I18n.f("autosetup.ui.infoLegacyNotPlacedInUse", "@@@", inUse), "@@@");

            assertTrue(said.stream().anyMatch(message -> message.contains(notPlaced)), "the import did not say why it"
                + " placed none of the file's trains: " + said);

            String sentence = I18n.f("autosetup.ui.infoLegacyNotPlacedInUse", "@@@", inUse,
                I18n.f("layout.ui.menuPlaceLocomotive", String.valueOf((char) 0x2026)));

            final String remedy = sentence.substring(sentence.indexOf("@@@") + 3);

            assertTrue(said.stream().anyMatch(message -> message.contains(remedy)), "the not-placed line does not end"
                + " with a door that puts one of those trains down (RLU5-C1): " + said);

            assertEquals(priorityIn(session, inUse, prioritised), carried[1], "the priority the old file carried into "
                + inUse + " was captured over by the reload after the import (RLU4-C2, RLA-C2): " + said);

            assertTrue(said.contains(I18n.f("autosetup.ui.confirmImportFillsGapsInUse", inUse)), "the question into "
                + inUse + ", the configuration in use, promised the file's trains, and Yes placed none (RLU4-C3): "
                + said);
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * MT-298 as its steps run it: the imported configuration chosen, a maximum changed by hand in it, and the same file
     * imported again into it by name, which fills gaps and keeps the hand change.
     *
     * MUTATION: refuse the configuration in use, or overwrite what is there, and this fails.
     */
    @Test
    public void testASecondImportIntoTheConfigurationInUseKeepsAHandMadeChange() throws Exception
    {
        assertTrue(MT298.isFile(), "precondition: the MT-298 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            SetupImport.importFromTheMenu(ui, MT298, "MT-298 run");

            Components.run(() -> ui.getAutonomyViewerPanel().load("MT-298 run", false));

            AutonomySession session = ui.getAutonomySession();

            assertEquals(ui.getActiveDiagramConfiguration(), "MT-298 run", "precondition: the imported configuration"
                + " could not be chosen");

            TileKey named = null;

            for (TileKey square : session.getReducer().getPoints().keySet())
            {
                String station = session.getStore().getPointName(square);

                if (station != null && !station.trim().isEmpty() && session.getStore().isStation(square)
                    && maxOf(session, square) > 0)
                {
                    named = square;

                    break;
                }
            }

            assertNotNull(named, "precondition: the import gave no named station a maximum on this diagram");

            final TileKey changed = named;
            final int corrected = maxOf(session, changed) + 3;
            final AutonomySession editing = session;

            Components.run(() ->
            {
                editing.stations().setPointProperty(changed, "maxTrainLength", corrected);
                ui.getAutonomyViewerPanel().load("MT-298 run", false, false);
            });

            List<String> said = SetupImport.importFromTheMenu(ui, MT298, "MT-298 run");

            session = ui.getAutonomySession();

            assertNotNull(placedIn(said), "the second import into the configuration in use did not happen: " + said);

            assertEquals(maxOf(session, changed), corrected, "the second import into the configuration in use replaced"
                + " the maximum set by hand between the two (MT-298): " + said);
        });
    }

    /**
     * A configuration of the older, bare shape imported into the configuration in use by its name is refused as a
     * bundle is, before anything is asked or written.
     *
     * MUTATION: refuse only a bundle, and this fails.
     */
    @Test
    public void testABareConfigurationIntoTheConfigurationInUseIsRefused() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final List<String> before = setupNow(session, inUse);

            JSONObject bare = new JSONObject(before.get(0));

            String first = bare.getJSONObject("points").keys().next();

            bare.getJSONObject("points").getJSONObject(first).put("priority", 7);

            assertEquals(SessionImport.detectImportFormat(bare), SessionImport.ImportFormat.CONFIGURATION,
                "precondition: the configuration's own shape is not read as a configuration on its own");

            File file = File.createTempFile("tc-configuration", ".json");

            file.deleteOnExit();

            write(file, bare);

            List<String> said = SetupImport.importFromTheMenu(ui, file, inUse);

            session = ui.getAutonomySession();

            assertTrue(said.contains(I18n.f("autosetup.ui.errorImportIntoConfigurationInUse", inUse, whereChosen(inUse))),
                "a configuration of the older shape was imported over " + inUse + ", the configuration in use - the reload"
                + " then captured the running railway back over it (RLU4-B1): " + said);

            assertFalse(said.contains(I18n.f("autosetup.ui.confirmImportOverwrites", inUse)), "the door asked to replace "
                + inUse + " after refusing it: " + said);

            assertTheSetupIs(before, session, inUse, "an import refused changed " + inUse);
        });
    }

    /**
     * An old file into the configuration in use while autonomy runs is refused, as Delete beside it is, and changes
     * nothing.  The reload's capture would take back the homes and settings the import had just written.
     *
     * MUTATION: let it in while autonomy runs, and this fails.
     */
    @Test
    public void testAnOldFileIntoTheConfigurationInUseIsRefusedWhileAutonomyRuns() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final List<String> before = setupNow(session, inUse);

            autonomyIsBusy(ui, true);

            List<String> said = SetupImport.pressImport(ui, MT491, inUse, Collections.emptySet()).said;

            session = ui.getAutonomySession();

            assertTrue(said.contains(I18n.t("ui.main.errorNoEditsWhileRunning")), "an old file was taken into "
                + inUse + ", the configuration in use, while autonomy runs (RLU4-C1), or refused without saying what to"
                + " do instead (RLU5-C2, RLA5-C1): " + said);

            assertTheSetupIs(before, session, inUse, "an import refused changed " + inUse);
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * A setup edit a run declined to apply, written to the file and waiting for the rebuild that carries it, survives
     * an old file's import into the configuration in use or beside it: a fold of the older layout over it is refused.
     *
     * MUTATION: fold without asking whether an edit waits, before the import or at the reload, and this fails.
     */
    @Test
    public void testAnImportDoesNotFoldAnEditWaitingForItsRebuild() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final TileKey edited = aStationTheFileGivesNoPriority(session, MT491);

            assertNotNull(edited, "precondition: the MT-491 file gives a priority to every station of his railway");

            final AutonomySession editing = session;

            Components.run(() -> editing.stations().setPointProperty(edited, "priority", 5));

            anEditIsDeclined(ui, true);

            List<String> said = SetupImport.importFromTheMenu(ui, MT491, inUse);

            session = ui.getAutonomySession();

            assertNotNull(placedIn(said), "precondition: the old file was not imported into " + inUse + ": " + said);

            assertEquals(priorityIn(session, inUse, edited), Integer.valueOf(5), "an edit waiting for its rebuild was"
                + " folded away by the import into " + inUse + ", the configuration in use (RLD4-C3): " + said);

            final AutonomySession again = session;

            Components.run(() -> again.stations().setPointProperty(edited, "priority", 6));

            anEditIsDeclined(ui, true);

            said = SetupImport.importFromTheMenu(ui, MT491, "MT-491 beside");

            session = ui.getAutonomySession();

            assertTrue(session.getStore().getConfigurationNames().contains("MT-491 beside"), "precondition: the import"
                + " made no configuration of the name given: " + said);

            assertEquals(priorityIn(session, inUse, edited), Integer.valueOf(6), "an edit waiting for its rebuild was"
                + " folded away by the reload of " + inUse + " after an import into another configuration (RLD4-C3): "
                + said);
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * Reloading the configuration running while a declined setup edit waits keeps every train where the run left it,
     * and the edit is then carried.
     *
     * MUTATION: reload without carrying the trains, or leave the flag up, and this fails.
     */
    @Test
    public void testAReloadWhileAnEditWaitsKeepsWhereTheRunLeftTheTrains() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final Object[] edit = anEditWaits(ui, session, inUse);

            final String[] move = moveAStandingTrain(ui, session);

            assertTheConfigurationHasItWhereItSetOff(session, inUse, move);

            anEditIsDeclined(ui, true);

            Components.run(() -> ui.getAutonomyViewerPanel().load(inUse, false));

            Layout after = ui.getModel().getAutoLayout();

            Point where = after.getLocomotiveLocation(ui.getModel().getLocByName(move[0]));

            assertNotNull(where, move[0] + " is off the railway after the reload");

            assertEquals(where.getName(), move[2],
                move[0] + ", moved by the run to " + move[2] + ", is back on " + move[1]
                + " after a reload made while an edit waited - the square it stands on reads free (RLA5-B1)");

            assertFalse(anEditIsDeclined(ui), "the reload carried the edit and left the flag up, so every later"
                + " reload repeats this");

            assertTheEditStands(ui.getAutonomySession(), inUse, edit, "after a reload made while it waited (RLA5-B1)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * The reload after a track-diagram edit or a page operation, while a declined setup edit waits, keeps every train
     * where the run left it.  The reset forgets the configuration's name first, so carrying must not depend on a named
     * load.
     *
     * MUTATION: carry the trains only for a load that names the configuration running, and this fails.
     */
    @Test
    public void testAnEditCompletedWhileAnEditWaitsKeepsWhereTheRunLeftTheTrains() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final Object[] edit = anEditWaits(ui, session, inUse);

            final String[] move = moveAStandingTrain(ui, session);

            assertTheConfigurationHasItWhereItSetOff(session, inUse, move);

            anEditIsDeclined(ui, true);

            final CountDownLatch done = new CountDownLatch(1);

            Components.run(() -> ui.layoutEditingComplete(done::countDown));

            assertTrue(done.await(180, TimeUnit.SECONDS), "precondition: the edit's completion never finished");

            Components.drain(6);

            assertStandsWhereItWasMoved(ui, move, "after an edit completed while a setup edit waited (RLV6-B1, a)");

            assertFalse(anEditIsDeclined(ui), "the reload carried the edit and left the flag up");

            assertTheEditStands(ui.getAutonomySession(), inUse, edit, "after an edit completed while it waited"
                + " (RLV6-B1, a)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * Choosing another configuration while a declined setup edit waits leaves the one it leaves with every train where
     * the run left it (door b): the one running is carried first, then folded as any configuration left is.
     *
     * MUTATION: load the other configuration without carrying the one running, and this fails.
     */
    @Test
    public void testChoosingAnotherConfigurationWhileAnEditWaitsKeepsWhereTheRunLeftTheTrains() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            session = importASecondConfiguration(ui, inUse);

            final Object[] edit = anEditWaits(ui, session, inUse);

            final String[] move = moveAStandingTrain(ui, session);

            assertTheConfigurationHasItWhereItSetOff(session, inUse, move);

            anEditIsDeclined(ui, true);

            Components.run(() -> ui.getAutonomyViewerPanel().load("MT-491 other", false));

            session = ui.getAutonomySession();

            TileKey movedTo = session.getStationIndex().squareOf(move[2]);

            assertTrue(move[0].equals(trainOn(session, inUse, movedTo)), move[0] + ", moved by"
                + " the run to " + move[2] + ", is not there in " + inUse + " after another configuration was chosen while"
                + " a setup edit waited - " + inUse + " keeps it where it set off (RLV6-B1, b)");

            assertFalse(anEditIsDeclined(ui), "choosing another configuration left the flag up");

            assertTheEditStands(session, inUse, edit, "after another configuration was chosen while it waited - the"
                + " configuration left was folded from the layout built before it (RLV6-B1, b; RLD4-C3)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * A reload of the configuration running, confirmed while autonomy is busy and a declined setup edit waits, replaces
     * the running layout with every train carried across (door c), not through the editor doors' rebuild, which does
     * nothing while busy.
     *
     * MUTATION: send the reload through a door that refuses while busy, and this fails.
     */
    @Test
    public void testAReloadConfirmedWhileBusyAndAnEditWaitsIsMade() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final Object[] edit = anEditWaits(ui, session, inUse);

            final String[] move = moveAStandingTrain(ui, session);

            assertTheConfigurationHasItWhereItSetOff(session, inUse, move);

            final Object before = ui.getModel().getAutoLayout();

            autonomyIsBusy(ui, true);

            anEditIsDeclined(ui, true);

            List<String> asked = Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load(inUse, true));

            assertTrue(asked.contains(I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives")), "precondition: the"
                + " reload did not ask to stop the trains: " + asked);

            assertTrue(ui.getModel().getAutoLayout() != before, "the reload the operator confirmed, while autonomy was"
                + " busy and a setup edit waited, did nothing - the old layout runs on, reading busy (RLV6-B1, c)");

            assertStandsWhereItWasMoved(ui, move, "after a reload confirmed while busy (RLV6-B1, c)");

            assertTheEditStands(ui.getAutonomySession(), inUse, edit, "after a reload confirmed while busy"
                + " (RLV6-B1, c)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * A reload the operator asks for, while a declined setup edit waits, stops a train driven by hand, as the same
     * reload does with nothing waiting (*"whether the OPERATOR asked for a different railway.  Choosing a configuration
     * is that"*).
     *
     * MUTATION: load quietly while an edit waits, and this fails.
     */
    @Test
    public void testAReloadAskedForWhileAnEditWaitsStopsTheTrainsAsAnyOtherDoes() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final Object[] edit = anEditWaits(ui, session, inUse);

            final Locomotive driven = ui.getModel().getLocByName(
                ui.getModel().getLocList().get(0));

            driven.setSpeed(40);

            assertEquals(driven.getSpeed(), 40, "precondition: the locomotive's speed could not be set by hand");

            anEditIsDeclined(ui, true);

            Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load(inUse, true));

            Settle.until(() -> driven.getSpeed() == 0, 10000);

            assertEquals(driven.getSpeed(), 0, driven.getName() + ", driven by hand, rolls on across a reload the operator"
                + " chose while a setup edit waited - the same reload with nothing waiting stops it (RLV6-C1)");

            assertTheEditStands(ui.getAutonomySession(), inUse, edit, "after a reload asked for while it waited"
                + " (RLV6-C1)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * Saving a route while autonomy runs leaves the run alone: a route is no page of the diagram, so the route
     * editor's Save must not complete a diagram edit.  Running as `isRunning` reads it, set after the move.
     *
     * MUTATION: complete a diagram edit after the route editor's Save, and this fails.
     */
    @Test
    public void testSavingARouteWhileAutonomyRunsLeavesTheRunAlone() throws Exception
    {
        final String routeName = "RLV7-A1 route";

        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final String[] move = moveAStandingTrain(ui, session);

            final Layout railway = ui.getModel().getAutoLayout();

            final List<RouteCommand> commands = Collections.singletonList(RouteCommand.RouteCommandAccessory(93,
                Accessory.accessoryDecoderType.MM2, true));

            assertTrue(ui.getModel().newRoute(routeName, commands, 0,
                Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null), "precondition: the route was"
                + " not made");

            final Object before = ui.getModel().getRoute(routeName);

            Reflect.set(Layout.class, railway, "running", true);

            assertTrue(ui.getModel().isAutonomyRunning(), "precondition: autonomy does not read as running");

            assertTrue(MainWindow.<Boolean>part(ui, "noEditorOpen"),
                "precondition: the window reads an editor as open");

            final RouteEditorWindow editor = Components.onTheEventThread(() -> new RouteEditorWindow(ui, routeName,
                ui.getModel().getRoute(routeName)));

            try (Answering answering = Answering.start(question -> null))
            {
                Components.run(() -> Reflect.call(RouteEditorWindow.class, editor, "onSave"));

                Settle.until(() -> MainWindow.part(ui, "noEditorOpen"), 180000);

                Components.drain(6);

                assertTrue(ui.getModel().getRoute(routeName) != null && ui.getModel().getRoute(routeName) != before,
                    "precondition: the route editor's Save did not save the route: " + answering.asked());

                assertTrue(answering.asked().isEmpty(), "saving a route while autonomy runs asked to abandon the run"
                    + " (RLV7-A1): " + answering.asked());

                assertTrue(ui.getModel().getAutoLayout() == railway, "saving a route while autonomy runs replaced the"
                    + " running layout (RLV7-A1)");

                assertEquals(ui.getActiveDiagramConfiguration(), inUse, "saving a route while autonomy runs forgot the"
                    + " configuration running, so nothing can fold where the run leaves the trains (RLV7-A1)");

                assertStandsWhereItWasMoved(ui, move, "after a route was saved while autonomy ran (RLV7-A1)");
            }
        }, ui ->
        {
            if (ui != null) Reflect.set(Layout.class, ui.getModel().getAutoLayout(), "running", false);

            if (ui != null && ui.getModel().getRoute(routeName) != null) ui.getModel().deleteRoute(routeName);
        });
    }

    /**
     * A reload the operator confirms while a train is under way is made, with that train where it set off.  A layout
     * holding a path is folded with each train under way written on one point, so the Auto tab's settings, a captured
     * timetable and the destination turns not yet written down are kept too.
     *
     * MUTATION: fold each point's occupant, read each point's occupant, or leave the turns on the old railway, and this
     * fails.
     */
    @Test
    public void testAReloadConfirmedWhileATrainIsUnderWayIsMade() throws Exception
    {
        reloadConfirmedWhileATrainIsUnderWay(false);
    }

    /**
     * The same while a declined setup edit waits; reading each point's occupant would carry the train to whichever
     * point of its path the layout met last, with the square it stood on reading free.
     *
     * MUTATION: read each point's occupant, and this fails.
     */
    @Test
    public void testAReloadWhileAnEditWaitsKeepsATrainUnderWayWhereItSetOff() throws Exception
    {
        reloadConfirmedWhileATrainIsUnderWay(true);
    }

    /** The two above: a train dispatched and stopped short of any sensor, then a reload of the configuration running. */
    private static void reloadConfirmedWhileATrainIsUnderWay(boolean editWaits) throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final Object[] edit = editWaits ? anEditWaits(ui, session, inUse) : null;

            final String[] move = moveAStandingTrain(ui, session);

            assertTheConfigurationHasItWhereItSetOff(session, inUse, move);

            // Set while idle, as the sliders are, before the train sets off: only a fold keeps them.
            final Layout idle = ui.getModel().getAutoLayout();

            if (!editWaits)
            {
                idle.setMaxDelay(7);
                idle.setMaxActiveTrains(5);
                idle.setTimetableCapture(true);
            }

            final Object[] dispatched = StandingTrain.dispatchATrain(ui, move[0]);

            final String train = (String) dispatched[0];
            final String from = (String) dispatched[1];
            final String bound = (String) dispatched[2];

            final Layout before = ui.getModel().getAutoLayout();

            assertTrue(ui.getModel().isAutonomyRunning(), "precondition: autonomy does not read busy with " + train
                + " under way");

            final int captured = before.getTimetableSnapshot().size();

            if (!editWaits)
            {
                assertTrue(captured > 0, "precondition: capture was on and " + train + " was sent, and the timetable"
                    + " captured nothing");
            }

            // Turns are written only while the railway is idle, so during a run every one made since it started is
            // still owed.
            Map<String, String> owed = new HashMap<>();

            owed.put("RLV9-C1 nobody", "RLV9-C1 nowhere");

            before.journeys().restoreReversalsOnArrival(owed);

            String[] read = TrainControlUI.whereTheTrainsAre(before).get(train);

            assertEquals(read == null ? null : read[0], from, train + ", under way from " + from + " to " + bound + " and"
                + " past no sensor yet, is read as standing on " + (read == null ? "no point" : read[0]) + " (RLV7-C1)");

            if (editWaits) anEditIsDeclined(ui, true);

            List<String> asked = Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load(inUse, true));

            assertTrue(asked.contains(I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives")), "precondition: the"
                + " reload did not ask to stop the trains: " + asked);

            assertTrue(ui.getModel().getAutoLayout() != before, "the reload the operator confirmed with " + train
                + " under way was not made - the railway was folded with it on every point of its path, and the rebuild"
                + " refused one locomotive in two places (RLV7-B1): " + asked);

            Point where = ui.getModel().getAutoLayout()
                .getLocomotiveLocation(ui.getModel().getLocByName(train));

            assertNotNull(where, train + " is off the railway after the reload");

            assertEquals(where.getName(), from, train + ", stopped on its way from " + from + " to " + bound + " short of"
                + " any sensor, is modelled on " + where.getName() + " after the reload (RLV7-C1)");

            assertStandsWhereItWasMoved(ui, move, "after a reload confirmed with a train under way (RLV7-B1)");

            assertFalse(ui.getModel().isAutonomyRunning(), "autonomy still reads busy after the reload");

            assertEquals(ui.getModel().getAutoLayout().journeys().turnedOnArrivalAt("RLV9-C1 nobody"), "RLV9-C1 nowhere", "a turn"
                + " the railway owed when the reload was confirmed with " + train + " under way is gone - dropped with the"
                + " railway the reload replaced (RLV9-C1)");

            assertEquals(squaresPlacing(ui.getAutonomySession(), inUse, train), 1, inUse + " places " + train + " on"
                + " other than one square after the reload (RLV7-B1)");

            if (!editWaits)
            {
                Layout after = ui.getModel().getAutoLayout();

                assertEquals(after.getMaxDelay(), 7, "the reload with " + train + " under way put the Auto tab's maximum"
                    + " delay back to the file's (RLV8-B1)");

                assertEquals(after.getMaxActiveTrains(), 5, "the reload with " + train + " under way put the Auto tab's"
                    + " maximum active trains back to the file's (RLV8-B1)");

                assertEquals(after.getTimetableSnapshot().size(), captured, "the reload with " + train + " under way"
                    + " lost the timetable captured this session (RLV8-B1)");
            }

            if (editWaits)
            {
                assertFalse(anEditIsDeclined(ui), "the reload carried the edit and left the flag up");

                assertTheEditStands(ui.getAutonomySession(), inUse, edit, "after a reload with a train under way");
            }
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * Choosing another configuration while a train is under way leaves the configuration running with that train on one
     * square, where it set off.
     *
     * MUTATION: fold a layout that holds a path, and this fails.
     */
    @Test
    public void testChoosingAnotherConfigurationWhileATrainIsUnderWayStandsItOnce() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            session = importASecondConfiguration(ui, inUse);

            final String[] move = moveAStandingTrain(ui, session);

            final Object[] dispatched = StandingTrain.dispatchATrain(ui, move[0]);

            final String train = (String) dispatched[0];
            final String from = (String) dispatched[1];

            List<String> asked = Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load("MT-491 other", true));

            assertTrue(asked.contains(I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives")), "precondition: the"
                + " load did not ask to stop the trains: " + asked);

            assertEquals(ui.getActiveDiagramConfiguration(), "MT-491 other", "precondition: the configuration chosen"
                + " is not running: " + asked);

            session = ui.getAutonomySession();

            assertEquals(squaresPlacing(session, inUse, train), 1, inUse + ", left while " + train + " was under way,"
                + " places it on other than one square, and will not load again until each is cleared by hand"
                + " (RLV7-B1)");

            assertTrue(train.equals(trainOn(session, inUse, session.getStationIndex().squareOf(from))),
                inUse + " does not have " + train + " where it set off, " + from + ", short of any sensor (RLV7-C1)");

            assertTrue(move[0].equals(trainOn(session, inUse, session.getStationIndex().squareOf(move[2]))),
                inUse + " does not have " + move[0] + " where the run moved it, " + move[2] + ", after another"
                    + " configuration was chosen with a train under way - it was neither carried nor folded (RLV7-B1)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * Choosing another configuration while a setup edit waits, where the configuration running cannot be used with that
     * edit, is refused and says why: the configuration running stays loaded with its errors and the flag does not stay
     * up over the configuration chosen.
     *
     * MUTATION: load the configuration chosen whether or not the one running was carried, and this fails.
     */
    @Test
    public void testChoosingAnotherConfigurationWhileAnEditThatBreaksTheOneRunningWaitsIsRefused() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            SetupImport.importFromTheMenu(ui, MT491, "MT-491 other");

            session = ui.getAutonomySession();

            assertTrue(session.getStore().getConfigurationNames().contains("MT-491 other"), "precondition: the import made"
                + " no second configuration");

            final String[] move = moveAStandingTrain(ui, session);

            final TileKey second = anEmptyStationSquare(ui, session, move);

            final AutonomySession editing = session;

            Components.run(() ->
            {
                editing.stations().setPointProperty(second, AutonomyBuilder.LOCOMOTIVE, new JSONObject().put("name",
                    move[0]));

                try
                {
                    editing.getStore().save();
                }
                catch (IOException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            assertEquals(squaresPlacing(session, inUse, move[0]), 2, "precondition: the edit did not place " + move[0]
                + " a second time in " + inUse + " - the store's active configuration is "
                + session.getStore().getActiveConfiguration());

            anEditIsDeclined(ui, true);

            final int logFrom = LogTap.logged().length();

            List<String> asked = Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load("MT-491 other", true));

            final String refusal = I18n.f("autosetup.ui.errorCannotKeepTrainsBeforeChoosing", inUse, "MT-491 other");

            assertTrue(asked.stream().anyMatch(said -> said.startsWith(refusal)), "choosing another configuration, while"
                + " the edit that waits stops " + inUse + " from building, did not say why it was refused (RLV7-C4): "
                + asked);

            assertEquals(ui.getActiveDiagramConfiguration(), inUse, "MT-491 other was loaded, and " + inUse + " was left"
                + " with its trains where they stood before the run (RLV7-C4)");

            assertFalse(asked.stream().anyMatch(said -> said.contains(" 0 ")), "the refusal counts nothing to deal with: "
                + asked);

            assertEquals(squaresPlacing(ui.getAutonomySession(), inUse, move[0]), 2, "the edit that waits in " + inUse
                + " was folded away by the refused choice");

            assertTrue(anEditIsDeclined(ui), "the flag came down, though the edit it guards still waits");

            assertFalse(LogTap.logged().substring(logFrom).contains(I18n.f("autosetup.ui.infoResumeFailed", inUse)), "the log"
                + " says " + inUse + " could not be loaded, about a load nobody made at start-up (RLV7-C4)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /** The three ways `load` refuses after the Yes: {door, whether a declined edit waits, whether another is chosen}. */
    @DataProvider
    public Object[][] loadsRefusedAfterTheYes()
    {
        return new Object[][] {
            {"the chosen configuration cannot be built", false, false},
            {"the one running cannot be carried before another", true, true},
            {"the one running cannot be carried into itself", true, false}};
    }

    /**
     * A load refused after the Yes that stopped every train ends the run it stopped (OB-564): nothing reads running,
     * no track stays held, and Start is accepted once the setup is put right, on the railway the refusal left in use.
     * Asked straight after the refusal: his railway is not simulated here, so no sensor ends the stopped journey.
     *
     * MUTATION: drop `endTheStoppedJourneys` from `AutonomyConfigurationsPanel.load`, and every door fails; or drop
     * `if (!ended)` or `if (ended) return true;` in `Journeys.executePath`, and the stop is logged as a failure.
     */
    @Test(dataProvider = "loadsRefusedAfterTheYes")
    public void testALoadRefusedAfterTheYesEndsTheRunItStopped(String door, boolean editWaits, boolean another)
        throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            if (another) session = importASecondConfiguration(ui, inUse);

            final Layout railway = ui.getModel().getAutoLayout();
            final String heldBefore = heldOn(railway);

            final Object[] sent = StandingTrain.dispatchATrain(ui, null);
            // LEFT OUT, a page a link points at: the blocking problem the build refuses on
            final Object leftOut = pageTwo(ui);
            final AutonomySession editing = session;

            Components.run(() -> editing.setPageExcluded(String.valueOf(leftOut), true));

            assertTrue(session.checks().hasBlockingProblems(), "precondition: leaving " + leftOut + " out leaves " + inUse
                + " buildable");

            anEditIsDeclined(ui, editWaits);

            final int logFrom = LogTap.logged().length();
            List<String> asked = Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load(another ? "MT-491 other" : inUse,
                true));

            assertTrue(asked.contains(I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives")), "precondition:"
                + " the load did not ask to stop the trains (" + door + "): " + asked);

            assertTrue(ui.getModel().getAutoLayout() == railway, "precondition: the load was not refused (" + door
                + "): " + asked);

            assertTrue(Settle.until(() -> !railway.isRunning(), 10000), "the run the Yes stopped still reads"
                + " running after the load was refused (" + door + "), so Start, Return Home and moving a train stay"
                + " refused: journey alive=" + ((Thread) sent[3]).isAlive());

            assertEquals(heldOn(railway), heldBefore, "track the stopped journey held is still held after the load was"
                + " refused (" + door + ")");

            // The stop the user asked for is no failure: neither logged as one nor thrown on to the journey's caller
            ((Thread) sent[3]).join(10000);
            for (String failure : new String[] {I18n.f("autolayout.errorRunStoppedByFailure", sent[0]),
                I18n.f("autolayout.errorHandDispatchFailed", sent[0]), "JourneyEnded"})
            {
                assertFalse(LogTap.logged().substring(logFrom).contains(failure), "the stopped journey logged " + failure + " ("
                    + door + ")");
            }

            // PUT RIGHT: the page back in and no edit waiting, so only the run could refuse Start
            Components.run(() -> ui.getAutonomySession().setPageExcluded(String.valueOf(leftOut), false));

            anEditIsDeclined(ui, false);

            final JButton start = MainWindow.part(ui, "startAutonomy");

            List<String> said = Answering.answeringYes(start::doClick);

            assertTrue(Settle.until(railway::isAutoRunning, 15000), "Start was not accepted after the refused"
                + " load (" + door + ") and the setup put right: " + said);
        }, ui ->
        {
            // Its run and the dispatched journey, which wait on sensors nothing sets here
            RunControl.retireEveryLayout();

            leaveItAtRest(ui);
        });
    }

    /** The edges and points a railway holds, by name, for a comparison before and after. */
    private static String heldOn(Layout railway)
    {
        StringBuilder held = new StringBuilder();

        for (Edge edge : railway.getEdges())
        {
            if (edge.isOccupied(null)) held.append(edge.getName()).append(' ');
        }

        for (Point point : railway.getPoints())
        {
            if (point.isOccupied()) held.append(point.getName()).append(' ');
        }

        return held.toString();
    }

    /** The window's page "2 - ...", which a link on his railway points at. */
    private static Object pageTwo(TrainControlUI ui) throws Exception
    {
        final JComboBox<?> pages = MainWindow.part(ui, "LayoutList");

        for (int i = 0; i < pages.getItemCount(); i++)
        {
            if (String.valueOf(pages.getItemAt(i)).startsWith("2 - ")) return pages.getItemAt(i);
        }

        throw new AssertionError("precondition: his railway has no page 2 to leave out");
    }

    /** A station square no train stands on, in the running layout or where the moved train set off. */
    private static TileKey anEmptyStationSquare(TrainControlUI ui, AutonomySession session, String[] move)
    {
        final Layout railway = ui.getModel().getAutoLayout();

        final Point setOff = railway.getPoint(move[1]);

        for (Point point : railway.getPoints())
        {
            if (point.isDestination() && point.isActive() && point.getCurrentLocomotive() == null
                && (setOff == null || !point.isSamePlaceAs(setOff))
                && session.getStationIndex().squareOf(point.getName()) != null)
            {
                return session.getStationIndex().squareOf(point.getName());
            }
        }

        throw new AssertionError("precondition: no empty station on his railway");
    }

    /**
     * A switch of railway forgets the railway it leaves: the flag a declined edit raised, and the name of the
     * configuration the reset forgot.  Choosing the folder already in use forgets nothing.  Driven through
     * `initializeTrackDiagram`: the same folder, a source named differently, then back.
     *
     * MUTATION: forget the railway on every switch, or on none, or leave the source switched to unrecorded, and this
     * fails.
     */
    @Test
    public void testASwitchOfRailwayForgetsTheRailwayItLeaves() throws Exception
    {
        final File[] folder = new File[1];

        SandboxedWindow.with("live-snapshot", copy -> folder[0] = copy.getFolder(), ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final String[] move = moveAStandingTrain(ui, session);

            anEditIsDeclined(ui, true);

            redraw(ui);

            Components.drain(6);

            assertEquals(ui.getActiveDiagramConfiguration(), null, "precondition: the switch left a configuration"
                + " running");

            assertTrue(anEditIsDeclined(ui), "choosing the folder already in use forgot the edit that waits, as"
                + " if it were another railway (RLV8-C5)");

            assertEquals(Reflect.getRun(ui, "forgottenByTheReset"), inUse, "choosing the folder already in use forgot"
                + " which configuration it ran (RLV8-C5)");

            assertTheFileHasItWhereItWasMoved(folder[0], inUse, session, move,
                "after the folder in use was chosen again while an edit waited (RSA21-A1)");

            Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load(inUse, true));

            assertStandsWhereItWasMoved(ui, move, "after the folder in use was chosen again and loaded (RLV8-C5)");

            // A copy of this railway's folder stands for a railway that is not this one.  Another train, so that where
            // its configuration has it and where it was moved to differ.
            final String source = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

            final File another = aCopyOf(new File(source));

            final AutonomySession leaving = ui.getAutonomySession();

            final String[] moved = moveATrain(ui, leaving,
                point -> !move[0].equals(point.getCurrentLocomotive().getName()));

            assertTheConfigurationHasItWhereItSetOff(leaving, inUse, moved);

            anEditIsDeclined(ui, true);

            TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, another.getAbsolutePath());

            try
            {
                redraw(ui);

                Components.drain(6);

                assertFalse(anEditIsDeclined(ui), "a switch of railway left the flag up, about a railway no"
                    + " longer shown (RLV7-C2)");

                assertEquals(Reflect.getRun(ui, "forgottenByTheReset"), null, "a switch of railway remembers the"
                    + " configuration the previous one ran, for a load to carry its trains across (RLV7-C2)");

                assertTheFileHasItWhereItWasMoved(new File(source), inUse, leaving, moved, "after a switch to another"
                    + " railway while an edit waited (RSA21-A1)");

                Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load(inUse, true));

                Point where = ui.getModel().getAutoLayout()
                    .getLocomotiveLocation(ui.getModel().getLocByName(moved[0]));

                assertNotNull(where, moved[0] + " is off the railway after the load");

                assertEquals(where.getName(), moved[1], "a load after a switch of railway carried " + moved[0] + " across"
                    + " from the railway left, by Point name (RLV7-C2)");

                anEditIsDeclined(ui, true);

                TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, source);

                redraw(ui);

                Components.drain(6);

                assertFalse(anEditIsDeclined(ui), "a switch back to the first source left the flag up, as if the"
                    + " railway shown were still the first's - the source switched to before was not remembered"
                    + " (RLV9-C7)");
            }
            finally
            {
                TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, source);

                deleteTheCopy(another);
            }
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * Unload retires the railway it unloads: a train its thread was driving is not driven on at the next sensor, and
     * the refresh the railway fires as its last thread ends builds no empty railway (`hasAutoLayout` would answer yes
     * about nothing).
     *
     * MUTATION: drop the railway at Unload without retiring it, or ask `getAutoLayout` for the Return Home button's
     * layout, and this fails.
     */
    @Test
    public void testAnUnloadRetiresTheRailwayItUnloads() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final Object[] dispatched = StandingTrain.dispatchATrain(ui, null);

            final Layout unloaded = ui.getModel().getAutoLayout();

            assertTrue(unloaded.isCurrentLayout(), "precondition: the railway running is not the current one");

            List<String> asked = Answering.answeringYes(() -> ui.autonomyLifecycle().unloadAutonomy());

            assertTrue(asked.contains(I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives")), "precondition:"
                + " Unload did not ask to stop the trains: " + asked);

            assertFalse(ui.getModel().hasAutoLayout(), "precondition: Unload left a railway loaded");

            assertFalse(unloaded.isCurrentLayout(), "the railway Unload dropped is still the current one, so the thread"
                + " driving " + dispatched[0] + " drives it on at line speed when it reaches the sensor it waits for"
                + " (RLV8-A1)");

            Reflect.call(Layout.class, unloaded, "announceRunFinished");

            Components.drain(6);

            assertFalse(ui.getModel().hasAutoLayout(), "the refresh the unloaded railway fires as its last thread ends"
                + " built an empty railway, which hasAutoLayout then answers yes about (RLV9-C2)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    @DataProvider
    public Object[][] doorsThatStopTheTrains()
    {
        return new Object[][] {{"a load"}, {"Unload Autonomy"}};
    }

    /**
     * A configuration loaded, or autonomy unloaded, while the switches for two trains just sent are being set does not wait
     * for them: after the Yes no switch is thrown but the one on its way (OB-805).
     *
     * MUTATION: in `PathLocks.configureEdge`, drop the stop check.
     */
    @Test(dataProvider = "doorsThatStopTheTrains")
    public void testTheYesDoesNotWaitForTheSwitchesOfTrainsJustSent(String door) throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();
            final List<String> beforeTheYes = Collections.synchronizedList(new ArrayList<>());
            final List<String> afterTheYes = Collections.synchronizedList(new ArrayList<>());

            // Each standing train's route with the most switches, the longest two of them
            final Map<Locomotive, List<Edge>> routes = new HashMap<>();
            for (Locomotive train : railway.getLocomotivesToRun())
            {
                railway.getPossiblePaths(train, true).stream().max(Comparator.comparingInt(
                    testTheImportDoorReadsAnOldFile::switchesOn)).ifPresent(path -> routes.put(train, path));
            }
            final List<Locomotive> sent = new ArrayList<>(routes.keySet());
            sent.sort(Comparator.comparingInt(train -> -switchesOn(routes.get(train))));
            assertTrue(sent.size() > 1 && switchesOn(routes.get(sent.get(0))) > 9, "precondition: no two long routes");

            ((org.traincontrol.marklin.MarklinControlStation) ui.getModel()).setSentMessageObserver(m ->
            {
                String command = AccessoryCommands.spelled(m);
                if (command != null) (railway.runs().stopsOrdered() == 0 ? beforeTheYes : afterTheYes).add(command);
            });

            for (Locomotive train : sent.subList(0, 2))
            {
                Thread send = new Thread(() -> railway.executePath(routes.get(train), train, 30, null), "dispatched by the claim");
                send.setDaemon(true);
                send.start();
                assertTrue(Components.waitFor(() -> !beforeTheYes.isEmpty(), 10000), "precondition: no switch was set");
            }

            pressYesAt(ui, door);
            assertTrue(railway.runs().stopsOrdered() > 0 && beforeTheYes.size() < switchesOn(routes.get(sent.get(0))),
                "precondition: the first route was set before the Yes");
            assertTrue(Components.waitFor(() -> !railway.isRunning(), 10000), "the trains sent are still being sent");

            // The signals of platforms follow the trains as the track goes back
            Set<Integer> ofPlatforms = new HashSet<>();
            for (Point point : railway.getPoints()) for (String signal : point.getProtectingSignals())
            {
                ofPlatforms.add(((org.traincontrol.marklin.MarklinAccessory) ui.getModel().getAccessoryByName(signal)).getUID());
            }
            List<String> thrown = new ArrayList<>(afterTheYes);
            thrown.removeIf(command -> ofPlatforms.contains(Integer.valueOf(command.split(" ")[0])));
            assertTrue(thrown.size() < 2, door + ": switches thrown after the Yes: " + thrown);
        }, ui ->
        {
            ((org.traincontrol.marklin.MarklinControlStation) ui.getModel()).setSentMessageObserver(null);
            leaveItAtRest(ui);
        });
    }

    /** The door taken as the user takes it, its question answered Yes. */
    private static void pressYesAt(TrainControlUI ui, String door) throws Exception
    {
        final Layout railway = ui.getModel().getAutoLayout();
        List<String> asked = Answering.answeringYes(() -> take(ui, door));

        assertTrue(asked.contains(I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives")), "precondition: "
            + door + " did not ask to stop the trains: " + asked);
        assertFalse(railway.isCurrentLayout(), "precondition: " + door + " left the railway in use");
    }

    private static void take(TrainControlUI ui, String door)
    {
        if (door.startsWith("a load")) ui.getAutonomyViewerPanel().load(ui.getActiveDiagramConfiguration(), true);
        else ui.autonomyLifecycle().unloadAutonomy();
    }

    @DataProvider
    public Object[][] stopsInATurnedTrainsPause()
    {
        return new Object[][] {{"a load"}, {"Unload Autonomy"}, {"a program's stop"}};
    }

    /**
     * A train sent by hand, turned, and caught by a load or Unload in its pause before it sets off is said not to be sent,
     * once and by its name (OB-849).  A program's own stop leaves it its route, so nothing is said.
     *
     * MUTATION: in `Journeys.executePathInternal`, leave out the return after the pause, and the two doors fail; have
     * `RunControl.pauseUnlessReplaced` answer false after any stop, and the program's does.
     */
    @Test(dataProvider = "stopsInATurnedTrainsPause", timeOut = 180000)
    public void testAHandSendCaughtInItsPauseIsSaidOnce(String stop) throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();
            final boolean program = stop.startsWith("a program");
            final List<Edge> route = aRouteSetOffTurned(railway);
            final Locomotive sent = railway.getPoints().stream().filter(p -> p.isSamePlaceAs(route.get(0).getStart()))
                .map(Point::getCurrentLocomotive).filter(java.util.Objects::nonNull).findFirst().get();
            final boolean forward = sent.goingForward();

            railway.setSimulate(false);
            railway.setMaxDelay(program ? 1 : 5);
            railway.setMinDelay(program ? 1 : 5);

            final List<String> said;
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                Components.run(() -> ui.sendATrainByHand(railway, route, sent));
                assertTrue(Components.waitFor(() -> sent.goingForward() != forward, 30000), "precondition: it was not turned");
                // The send's own question is answered by then
                final int asked = answering.asked().size();

                if (program)
                {
                    railway.stopEveryTrainWhereItIs();
                    railway.runs().endTheStoppedJourneys();
                }
                else Components.run(() -> take(ui, stop));

                assertTrue(Components.waitFor(() -> !railway.isRunning() && Thread.getAllStackTraces().keySet().stream()
                    .noneMatch(thread -> "sent by hand".equals(thread.getName())), 30000), "the send did not end");
                Components.settle();
                Questions.awaitAnswered();
                said = new ArrayList<>(answering.asked().subList(asked, answering.asked().size()));
            }

            assertEquals(sent.getSpeed(), 0, "the train was sent");
            said.remove(I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives"));
            assertEquals(String.join(" | ", said),
                program ? "" : I18n.f("autolayout.log.notSentAfterTheStop", sent.getName()), "what was said");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /** A route its train sets off on turned: one of the trains is put on the square it leaves from, free until then. */
    private static List<Edge> aRouteSetOffTurned(Layout railway) throws Exception
    {
        final Point.Allowed any = new Point.Allowed(Collections.<Locomotive>emptySet(), false);

        for (Point plain : railway.getPoints()) for (Point turning : railway.getPoints())
        {
            if (plain == turning || !plain.isSamePlaceAs(turning) || plain.isTerminus() || plain.isReversing()
                || !turning.isTerminus() && !turning.isReversing()
                || plain.getCurrentLocomotive() != null || turning.getCurrentLocomotive() != null) continue;

            final String side = turning.getArrivalSide() == null ? "W" : turning.getArrivalSide();

            for (Locomotive train : railway.getLocomotivesToRun())
            {
                final Point home = railway.getLocomotiveLocation(train);
                if (home == null || !train.isReversible()) continue;

                home.setLocomotive(null);
                plain.setLocomotive(train);
                plain.setCellsBySide(new JSONObject(), side, any, new Point.Allowed(Collections.singleton(train), false));
                turning.setCellsBySide(new JSONObject(), side, any, any);

                for (List<Edge> way : railway.getPossiblePaths(train, true))
                {
                    final Point end = way.get(way.size() - 1).getEnd();
                    if (way.get(0).getStart() == turning && !end.isTerminus() && !end.isReversing()) return way;
                }

                plain.setCellsBySide(null, null, null, null);
                turning.setCellsBySide(null, null, null, null);
                plain.setLocomotive(null);
                home.setLocomotive(train);
            }
        }

        throw new AssertionError("precondition: no train could set off turned");
    }

    @DataProvider
    public Object[][] stopsBeforeATrainSetsOff()
    {
        return new Object[][] {{"a load", false}, {"a load", true}, {"a load with an edit waiting", false},
            {"a load with an edit waiting", true}, {"Unload Autonomy", false}, {"Unload Autonomy", true}};
    }

    /**
     * A load or Unload while a train's switches are being set, or checked by a station that answers nothing, leaves the
     * train's exit signal red, not green before the standing train (OB-849).
     *
     * MUTATION: in `AutonomyLifecycle.prepareAutonomyReload`, take out `awaitTheGiveBack`: the four rows of the check and
     * of the edit fail; the other two hold through the capture alone.
     */
    @Test(dataProvider = "stopsBeforeATrainSetsOff")
    public void testTheYesLeavesTheExitSignalRed(String door, boolean checked) throws Exception
    {
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();

            // The shortest route of six switches or more out of a platform with an exit signal
            List<Edge> path = null;
            Locomotive train = null;
            for (Locomotive one : railway.getLocomotivesToRun()) for (List<Edge> way : railway.getPossiblePaths(one, true))
            {
                if (way.get(0).getStart().getProtectingSignals().isEmpty() || switchesOn(way) < 6
                    || path != null && switchesOn(way) >= switchesOn(path)) continue;
                path = way;
                train = one;
            }
            assertNotNull(path, "precondition: no train stands behind an exit signal");

            final List<Edge> route = path;
            final Locomotive sent = train;
            final Accessory exit = ui.getModel().getAccessoryByName(route.get(0).getStart().getProtectingSignals().get(0));

            // Before the command: a simulated answer still on its way turned the signal red after the route's green
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;
            exit.setState(Accessory.accessorySetting.RED);
            railway.setSimulate(false);
            if (door.endsWith("waiting")) anEditIsDeclined(ui, true);

            final Thread send = new Thread(() -> railway.executePath(route, sent, 30, null), "dispatched by the claim");
            send.setDaemon(true);
            send.start();
            assertTrue(Components.waitFor(() -> checked ? Trips.isBeingChecked(send) : !exit.isRed(), 30000),
                "precondition: the switches are not being " + (checked ? "checked" : "set"));
            assertFalse(exit.isRed(), "precondition: the exit signal is not green");

            // Other answers of the station keep the check waiting up to the Yes, so its next look is a quarter second off
            final Thread answers = new Thread(() ->
            {
                while (railway.runs().stopsOrdered() == 0 && send.isAlive())
                {
                    synchronized (Accessory.actuationConfirmedMonitor) { Accessory.actuationConfirmedMonitor.notifyAll(); }
                    Components.waitFor(() -> railway.runs().stopsOrdered() > 0, 20);
                }
            });
            answers.setDaemon(true);
            answers.start();

            pressYesAt(ui, door);
            send.join(10000);

            assertFalse(send.isAlive(), "the send did not end");
            assertTrue(exit.isRed(), door + " left the exit signal green before the standing " + sent.getName());
            assertEquals(sent.getSpeed(), 0, "the train was sent");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    private static int switchesOn(List<Edge> path)
    {
        return path.stream().mapToInt(e -> e.getConfigCommands().size()).sum();
    }

    /**
     * Deleting the configuration running forgets the railway, as Unload does: the flag and the name the reset forgot.
     *
     * MUTATION: leave the delete door's forgetting out, and this fails.
     */
    @Test
    public void testADeletedSetupForgetsTheRailway() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            anEditIsDeclined(ui, true);

            Components.run(() -> ui.autonomySetupDeleted());

            Components.drain(4);

            assertFalse(ui.getModel().hasAutoLayout(), "precondition: the delete door left a railway loaded");

            assertFalse(anEditIsDeclined(ui), "deleting the setup left the flag up, with no railway for an edit"
                + " to wait for (RLV8-C7)");

            assertEquals(Reflect.getRun(ui, "forgottenByTheReset"), null, "deleting the setup remembers the"
                + " configuration it ran, for a load to carry its trains across (RLV8-C7)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * Unload forgets the railway it unloads: the flag, and the name the reset forgot.  Nothing then builds an empty
     * railway, so `hasAutoLayout` does not answer yes about nothing.
     *
     * MUTATION: leave the flag up at Unload, or ask `getAutoLayout` for the layout in the panel's list or before the
     * carry, and this fails.
     */
    @Test
    public void testAnUnloadForgetsTheRailway() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final Object view = MainWindow.part(ui, "coveredTrackView");
            Settle.until(() -> !theCoveredTrack(view).isEmpty(), 20000);

            assertFalse(theCoveredTrack(view).isEmpty(), "precondition: no track is washed as covered by a standing"
                + " train");

            anEditIsDeclined(ui, true);

            Answering.answeringYes(() -> ui.autonomyLifecycle().unloadAutonomy());

            assertFalse(ui.getModel().hasAutoLayout(), "precondition: Unload left a railway loaded");

            Settle.until(() -> theCoveredTrack(view).isEmpty(), 10000);

            assertTrue(theCoveredTrack(view).isEmpty(), "after Unload the diagram still washes the"
                + " track the unloaded configuration's trains covered (RLV8-C1)");

            // With the power on, the latency ping asked the model for its railway, which makes one where there is none.
            final Object powerWas = Reflect.get(MarklinControlStation.class, ui.getModel(), "powerState");

            try
            {
                Reflect.set(MarklinControlStation.class, ui.getModel(), "powerState", true);

                MainWindow.call(ui, "checkAutoLayoutLatency", 0.0);

                assertFalse(ui.getModel().hasAutoLayout(), "after Unload the latency ping built a railway, which"
                    + " hasAutoLayout then answers yes about (RLV8-C2)");

                Reflect.call(TimetableTab.class, ui.timetableTab(), "repaintTimetable");

                Components.drain(4);

                assertFalse(ui.getModel().hasAutoLayout(), "after Unload a timetable repaint - every milestone's"
                    + " refresh - built a railway (RLV8-C2)");
            }
            finally
            {
                Reflect.set(MarklinControlStation.class, ui.getModel(), "powerState", powerWas);
            }

            assertFalse(anEditIsDeclined(ui), "Unload left the flag up, with no railway for an edit to wait for"
                + " (RLV7-C2)");

            assertEquals(Reflect.getRun(ui, "forgottenByTheReset"), null, "Unload remembers the configuration it"
                + " unloaded, for a load to carry its trains across (RLV7-C2)");

            Components.run(() -> ((AutonomyConfigurationsPanel.Main) ui).carryTheTrainsAcross(() -> { }));

            assertFalse(ui.getModel().hasAutoLayout(), "a carry with no railway loaded built an empty one, which"
                + " hasAutoLayout then answers yes about (RLV7-C2, CS3-C4)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /** The squares the diagram washes as covered by a train. */
    private static Map<?, ?> theCoveredTrack(Object view)
    {
        try
        {
            return (Map<?, ?>) Reflect.get(CoveredTrackView.class, view, "coveredTrack");
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Stop Using Autonomy keeps what the run did: a train the run moved where it was moved, the Auto tab's settings,
     * and a train under way once, where it set off.  Unload folds before it clears the model.
     *
     * MUTATION: leave Unload's fold out, or fold each point's occupant, and this fails.
     */
    @Test
    public void testAnUnloadKeepsWhereTheRunLeftTheTrains() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final String[] move = moveAStandingTrain(ui, session);

            assertTheConfigurationHasItWhereItSetOff(session, inUse, move);

            final Layout running = ui.getModel().getAutoLayout();

            final int delay = running.getMaxDelay() == 7 ? 8 : 7;

            running.setMaxDelay(delay);

            final Object[] dispatched = StandingTrain.dispatchATrain(ui, move[0]);

            final String train = (String) dispatched[0];
            final String from = (String) dispatched[1];

            List<String> asked = Answering.answeringYes(() -> ui.autonomyLifecycle().unloadAutonomy());

            assertTrue(asked.contains(I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives")), "precondition:"
                + " Unload did not ask to stop the trains: " + asked);

            assertFalse(ui.getModel().hasAutoLayout(), "precondition: Unload left a railway loaded");

            Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load(inUse, true));

            assertTrue(ui.getModel().hasAutoLayout(), "precondition: " + inUse + " did not load again");

            assertStandsWhereItWasMoved(ui, move, "after Stop Using Autonomy and a load (RLV9-A1)");

            assertEquals(ui.getModel().getAutoLayout().getMaxDelay(), delay, "Stop Using Autonomy put the Auto tab's"
                + " maximum delay back to the file's (RLV9-A1)");

            Point where = ui.getModel().getAutoLayout()
                .getLocomotiveLocation(ui.getModel().getLocByName(train));

            assertNotNull(where, train + " is off the railway after Stop Using Autonomy and a load");

            assertEquals(where.getName(), from, train + ", under way from " + from + " when Stop Using Autonomy stopped it,"
                + " is modelled on " + where.getName() + " after a load (RLV9-A1)");

            assertEquals(squaresPlacing(ui.getAutonomySession(), inUse, train), 1, inUse + " places " + train + " on"
                + " other than one square after Stop Using Autonomy (RLV9-A1)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * A reload confirmed while Return Home runs keeps the configuration's own timetable: the fold must not write
     * Return Home's borrowed plan into it.
     *
     * MUTATION: fold the timetable the railway holds, and this fails.
     */
    @Test
    public void testAReloadDuringReturnHomeKeepsHisTimetable() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = session.getStore().getActiveConfiguration();

            final Layout railway = ui.getModel().getAutoLayout();

            List<JSONObject> his = new ArrayList<>();

            for (TimetablePath entry : railway.getTimetable()) his.add(entry.toJSON());

            assertFalse(his.isEmpty(), "precondition: " + inUse + " has no timetable of its own");

            HomeStaging.Plan plan = railway.loadReturnToHomeTimetable();

            assertTrue(plan.isPossible() && railway.isTimetableSequential(), "precondition: Return Home's plan did not"
                + " take the timetable (" + plan.getMoves().size() + " moves)");

            final Object[] dispatched = StandingTrain.dispatchATrain(ui, null);

            List<String> asked = Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load(inUse, true));

            assertTrue(ui.getModel().getAutoLayout() != railway, "precondition: the reload was not made: " + asked);

            JSONObject globals = ui.getAutonomySession().getStore().getConfiguration(inUse)
                .optJSONObject("globals");

            assertNotNull(globals, "precondition: " + inUse + " has no settings after the reload");

            assertFalse(globals.optBoolean("timetableSequential", false), "a reload confirmed while Return Home ran wrote"
                + " its plan into " + inUse + " as the timetable, marked to run one train at a time (RLV9-B1)");

            JSONArray stored = globals.optJSONArray("timetable");

            assertNotNull(stored, inUse + " has no timetable after a reload confirmed while Return Home ran (RLV9-B1)");

            assertEquals(stored.length(), his.size(), inUse + "'s timetable after a reload confirmed while Return Home ran"
                + " is not his (RLV9-B1): " + stored);

            for (int i = 0; i < his.size(); i++)
            {
                assertTrue(his.get(i).similar(stored.getJSONObject(i)), inUse + "'s timetable entry " + i + " after a"
                    + " reload confirmed while Return Home ran is not his (RLV9-B1): " + stored.getJSONObject(i)
                    + " for " + his.get(i));
            }

            assertFalse(ui.getModel().getAutoLayout().isTimetableSequential(), "the railway loaded after a reload"
                + " confirmed while Return Home ran runs its timetable one train at a time (RLV9-B1)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * The folder the Central Station's layout is downloaded into is the source a later switch compares with: the
     * Download door opens the copy through `openLayoutFolder`, which records it, or choosing that folder again reads as
     * a switch and every moved train stands back where it set off.
     *
     * MUTATION: drop the `sourceIsNow` call from `TrainControlUI.initializeTrackDiagram`, and this fails.
     */
    @Test
    public void testTheFolderDownloadedIntoIsTheSourceASwitchComparesWith() throws Exception
    {
        final String source = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            final String folder = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

            assertFalse(folder.isEmpty(), "precondition: the sandbox's railway is not a folder of his");

            MainWindow.set(ui, "railwaySource", "");

            Components.run(() -> ui.openLayoutFolder(new File(folder)));

            Components.drain(6);

            assertEquals(MainWindow.<String>part(ui, "railwaySource"),
                TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF,
                ""), "after a download the source a later switch compares with is not the folder downloaded into"
                + " (RLV9-C8)");

            anEditIsDeclined(ui, true);

            redraw(ui);

            Components.drain(6);

            assertTrue(anEditIsDeclined(ui), "the folder a download went into, chosen again, forgot the edit that"
                + " waits, as if it were another railway (RLV9-C8)");
        }, ui ->
        {
            TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, source);

            anEditIsDeclined(ui, false);
        });
    }

    /**
     * Stop Using Autonomy while a declined edit waits keeps where the trains stand, and the edit: its fold would take
     * the edit away, so the trains must be kept another way.
     *
     * MUTATION: keep nothing at Unload while an edit waits, or fold the whole running layout then, and this fails.
     */
    @Test
    public void testAnUnloadWhileAnEditWaitsKeepsWhereTheRunLeftTheTrains() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = theConfigurationRunning(ui, session);

            final Object[] edit = anEditWaits(ui, session, inUse);

            final String[] move = moveAStandingTrain(ui, session);

            assertTheConfigurationHasItWhereItSetOff(session, inUse, move);

            anEditIsDeclined(ui, true);

            Answering.answeringYes(() -> ui.autonomyLifecycle().unloadAutonomy());

            assertFalse(ui.getModel().hasAutoLayout(), "precondition: Unload left a railway loaded");

            Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load(inUse, true));

            assertTrue(ui.getModel().hasAutoLayout(), "precondition: " + inUse + " did not load again");

            assertStandsWhereItWasMoved(ui, move, "after Stop Using Autonomy while an edit waited, and a load"
                + " (RLV10-B1)");

            assertTheEditStands(ui.getAutonomySession(), inUse, edit, "after Stop Using Autonomy and a load"
                + " (RLV10-B1)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * A turn the railway owes when Stop Using Autonomy is confirmed during a run is written into the configuration it
     * leaves: the train faces the way it came in (OB-189).
     *
     * MUTATION: leave the turns on the railway Unload drops, and this fails.
     */
    @Test
    public void testAnUnloadWritesTheTurnsTheRailwayOwes() throws Exception
    {
        turnOwedThen(true);
    }

    /**
     * The same where another configuration is chosen: the turns are the configuration left's, written into it with its
     * fold.
     *
     * MUTATION: leave the turns on the railway the choice replaces, and this fails.
     */
    @Test
    public void testChoosingAnotherConfigurationWritesTheTurnsTheRailwayOwes() throws Exception
    {
        turnOwedThen(false);
    }

    /** The two above: a turn owed during a run, then Unload, or another configuration chosen. */
    private static void turnOwedThen(boolean unload) throws Exception
    {
        SandboxedWindow.with("live-snapshot", copy ->
        {
            if (!unload) addAConfigurationLikeTheOneInUse("Other");
        }, ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = session.getStore().getActiveConfiguration();

            final Layout railway = ui.getModel().getAutoLayout();

            final Object[] dispatched = StandingTrain.dispatchATrain(ui, null);

            Point at = null;

            for (Point p : railway.getPoints())
            {
                Locomotive l = p.getCurrentLocomotive();

                if (at != null || l == null || l.getName().equals(dispatched[0]) || p.getArrivedFrom() == null) continue;

                if (railway.getActiveLocomotives().containsKey(l)) continue;

                TileKey square = session.getStationIndex().squareOf(p.getName());

                if (square == null || p.getArrivedFrom().equals(facingIn(session, inUse, square))) continue;

                for (Point q : railway.getPoints())
                {
                    if (q != p && p.isSamePlaceAs(q)) at = p;
                }
            }

            assertNotNull(at, "precondition: no standing train on a split square with a side recorded that its setup"
                + " facing is not");

            final String turned = at.getCurrentLocomotive().getName();
            final String came = at.getArrivedFrom();
            final TileKey square = session.getStationIndex().squareOf(at.getName());

            Map<String, String> owed = new HashMap<>();

            owed.put(turned, at.getName());

            railway.journeys().restoreReversalsOnArrival(owed);

            Components.run(() -> ui.diagramLocGestures().reconcileFacingWhenIdle());

            assertEquals(railway.journeys().turnedOnArrivalAt(turned), at.getName(), "precondition: the turn was written while "
                + dispatched[0] + " was under way");

            if (unload)
            {
                Answering.answeringYes(() -> ui.autonomyLifecycle().unloadAutonomy());

                assertFalse(ui.getModel().hasAutoLayout(), "precondition: Unload left a railway loaded");
            }
            else
            {
                Answering.answeringYes(() -> ui.getAutonomyViewerPanel().load("Other", true));

                assertEquals(ui.getActiveDiagramConfiguration(), "Other", "precondition: Other was not chosen");
            }

            assertEquals(facingIn(ui.getAutonomySession(), inUse, square), came, inUse + " has " + turned + ", turned"
                + " round at " + square + " during the run, facing the way it arrived after "
                + (unload ? "Stop Using Autonomy" : "another configuration was chosen") + " - the turn it owed was"
                + " dropped with the railway (RLV10-C1)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /** The facing a configuration records for a square, or null. */
    private static String facingIn(AutonomySession session, String configuration, TileKey square)
    {
        JSONObject points = session.getStore().getConfiguration(configuration).optJSONObject("points");

        JSONObject extras = points == null ? null : points.optJSONObject(square.toString());

        return extras == null || !extras.has(AutonomyBuilder.FACING) ? null : extras.getString(AutonomyBuilder.FACING);
    }

    /** A second configuration in the sandbox, a copy of the one in use under another name. */
    private static void addAConfigurationLikeTheOneInUse(String name) throws Exception
    {
        String root = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

        assertTrue(root.contains("tc-sandbox-layout"), "precondition: the layout preference is not the sandbox: " + root);

        File folder = new File(root, "config/autonomy");

        File[] configurations = folder.listFiles((dir, file) -> file.startsWith("configuration-") && file.endsWith(".json"));

        assertTrue(configurations != null && configurations.length > 0, "precondition: the sandbox has no configuration");

        JSONObject copy = DiskState.json(configurations[0]);

        copy.put("name", name);

        Files.write(new File(folder, "configuration-" + name + ".json").toPath(),
            copy.toString(2).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The editor opened for a finding outlines what the finding names, its own square and those beside it, and a
     * finding that names nothing beside its own is outlined as well (OB-352).
     *
     * MUTATION: open without the outline, or outline only a finding that names other squares, and this fails.
     */
    @Test
    public void testTheEditorOpenedForAFindingOutlinesWhatItNames() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            TileKey first = null;
            TileKey second = null;

            for (Point p : ui.getModel().getAutoLayout().getPoints())
            {
                TileKey square = p.isDestination() ? session.getStationIndex().squareOf(p.getName()) : null;

                if (square == null) continue;

                if (first == null) first = square;
                else if (second == null && !square.equals(first) && square.getPage().equals(first.getPage())) second = square;
            }

            assertNotNull(second, "precondition: no two stations on one page");

            AutonomyEditorPanel shown = AutonomyPanel.openTheEditorFor(ui, first, Collections.emptyList());

            assertTrue(shown.isOutlined(first), "the editor opened for a finding that names nothing beside its own does"
                + " not outline its square, as the editor's own list does (OB-352, RLV10-C3)");

            AutonomyPanel.closeTheEditor(ui);

            shown = AutonomyPanel.openTheEditorFor(ui, first, Collections.singletonList(second));

            assertTrue(shown.isOutlined(first) && shown.isOutlined(second), "the editor opened for a finding that names"
                + " another square does not outline both (RLV9-C5, RLV10-C5)");

            AutonomyPanel.closeTheEditor(ui);
        });
    }

    /**
     * A click on a train drawn on the diagram is a click on the station it stands on, to Test a Path and to Why Not
     * Moving? (OB-354).  Adam: *"if clicking on a locomotive in test a path / why not moving, make it register a click
     * on the station."*
     *
     * MUTATION: take the click where it lands, and this fails.
     */
    @Test
    public void testAClickOnATrainIsAClickOnItsStation() throws Exception
    {
        // Set, not toggled: the box is remembered in the preferences and a run's copy starts as Adam's own.
        final Preferences viewPrefs = Util.preferencesFor(TrainControlUI.class);

        final String trainsWas = viewPrefs.get("autonomyEditorTrains", null);

        SandboxedWindow.with("live-snapshot", copy -> viewPrefs.putBoolean("autonomyEditorTrains", true), ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            boolean tried = false;

            for (Point p : ui.getModel().getAutoLayout().getPoints())
            {
                final TileKey station = p.isDestination() ? session.getStationIndex().squareOf(p.getName()) : null;

                if (station == null || session.trains().getLocomotiveNameAt(station) == null) continue;

                LayoutDiagramComponent drawn = session.getGraph().getTiles().get(station);

                if (drawn == null || drawn.getType() != LayoutDiagramComponent.componentType.FEEDBACK)
                {
                    continue;
                }

                final AutonomyEditorPanel panel = AutonomyPanel.openTheEditorFor(ui, station, null);

                final LayoutLabel square = EditorWindow.square(MainWindow.openEditor(ui), station.getX(),
                    station.getY());

                // Within a third of a square of its middle, which the icon, three quarters of a square across, covers.
                final Component[] on = new Component[1];
                final java.awt.Point[] at = new java.awt.Point[1];

                Components.run(() ->
                {
                    Container diagram = square.getParent();

                    int span = Math.min(square.getWidth(), square.getHeight());

                    for (int dy = -span / 3; dy <= span / 3 && on[0] == null; dy++)
                    {
                        for (int dx = -span / 3; dx <= span / 3 && on[0] == null; dx += Math.max(1, span / 6))
                        {
                            if (dx * dx + dy * dy > span * span / 9) continue;

                            java.awt.Point there = new java.awt.Point(square.getX() + square.getWidth() / 2 + dx,
                                square.getY() + square.getHeight() / 2 + dy);

                            Component top = SwingUtilities.getDeepestComponentAt(diagram, there.x, there.y);

                            while (top != null && top.getMouseListeners().length == 0) top = top.getParent();

                            if (top != null && top != square)
                            {
                                on[0] = top;
                                at[0] = SwingUtilities.convertPoint(diagram, there, top);
                            }
                        }
                    }
                });

                if (on[0] == null || !panel.isShowingTrains())
                {
                    AutonomyPanel.closeTheEditor(ui);

                    continue;
                }

                tried = true;

                final JToggleButton test = AutonomyPanel.part(panel, "testButton");

                Components.run(test::doClick);

                // The start is marked in the stronger blue (FR-159)
                assertNotEquals(markOf(panel, station), ToolMark.PICKED, "precondition: " + station
                    + " is marked as the start before it is clicked");

                clickOn(on[0], at[0]);

                assertEquals(markOf(panel, station), ToolMark.PICKED, "a click on the train standing at "
                    + station + ", where "
                    + on[0].getClass().getSimpleName() + " is on top, did not start Test a Path there (OB-354)");

                final JToggleButton why = AutonomyPanel.part(panel, "whyButton");

                Components.run(why::doClick);

                clickOn(on[0], at[0]);

                assertEquals(AutonomyPanel.<TileKey>part(panel, "lastWhyTile"), station, "a click on the train"
                    + " standing at " + station
                    + ", where " + on[0].getClass().getSimpleName() + " is on top, did not ask Why Not Moving? about it"
                    + " (OB-354)");

                AutonomyPanel.closeTheEditor(ui);

                break;
            }

            assertTrue(tried, "precondition: no straight station of the frozen railway has a train drawn, with Show"
                + " Trains on, where something else is on top");
        }, ui ->
        {
            if (trainsWas == null) viewPrefs.remove("autonomyEditorTrains");
            else viewPrefs.put("autonomyEditorTrains", trainsWas);

            if (ui != null) AutonomyPanel.closeTheEditor(ui);
        });
    }

    /** Presses and lets go of the left button at a point of a component, as a click there arrives. */
    private static void clickOn(final Component on, final java.awt.Point at) throws Exception
    {
        for (int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED,
            MouseEvent.MOUSE_CLICKED})
        {
            Components.run(() -> on.dispatchEvent(new MouseEvent(on, id,
                System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, at.x, at.y, 1, false,
                MouseEvent.BUTTON1)));
        }

        Components.drain(4);
    }

    /** How the editor marks a square for its tools, asked on the event thread. */
    private static ToolMark markOf(AutonomyEditorPanel panel, TileKey tile)
    {
        return Components.onTheEventThread(() -> panel.annotationFor(tile).getToolMark());
    }

    /**
     * No setup edit is made while trains run (Adam: *"There should be no setup edit possible during a run"*).  Station
     * Settings, opened from the diagram's menu at rest and pressed after a run began, is refused at the press, and said.
     *
     * MUTATION: let the window's `act` write while trains run, and this fails.
     */
    @Test
    public void testASetupMenuOpenedAtRestRefusesOnceTrainsRun() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final Point stop = firstPoint(ui.getModel().getAutoLayout(), point -> point.isDestination()
                && session.getStationIndex().squareOf(point.getName()) != null);

            assertNotNull(stop, "precondition: no station on his railway");

            final TileKey at = session.getStationIndex().squareOf(stop.getName());

            final JPopupMenu menu = Components.onTheEventThread(() -> ui.buildAutonomyTileMenu(at));

            final JMenuItem opens = Menus.find(menu, I18n.t("autosetup.ui.menuStationSettings"));

            assertNotNull(opens, "precondition: the setup menu of " + at + " has no Station Settings");

            Components.run(opens::doClick);

            final AbstractButton choose = StationDoors.part(
                StationDoors.showing(StationSettingsWindow.class), "station.fullAutonomy", AbstractButton.class);

            final boolean was = session.stations().isAutoDestination(at);

            final Object[] dispatched = StandingTrain.dispatchATrain(ui, null);

            assertTrue(ui.getModel().isAutonomyRunning(), "precondition: autonomy does not read busy with " + dispatched[0]
                + " under way");

            List<String> asked = Answering.answeringYes(() -> StationDoors.fireThoughGrayed(choose));

            Components.drain(6);

            assertEquals(session.stations().isAutoDestination(at), was, "a window opened at rest wrote the setup when pressed"
                + " while " + dispatched[0] + " was under way - no setup edit is made during a run: " + asked);

            assertFalse(anEditIsDeclined(ui), "a setup menu clicked during a run left an edit waiting against"
                + " the running railway");

            assertTrue(asked.contains(I18n.t("ui.main.errorNoEditsWhileRunning")), "a setup menu clicked during a"
                + " run did not say why it did nothing: " + asked);
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * MT-779, as the user does it, through the Autonomy menu's own items and dialogs: Export, Import that file under a
     * new name, Import the old 2.7.4c file under another, Import it again and answer Yes, choose each imported
     * configuration, delete both under Manage, and choose your own again.  Yours stays in use.
     *
     * MUTATION: make an import switch to the configuration it brought in, drop the sentence saying which configuration
     * the old file went into, say something else for a bundle, write an empty file at Export, or have Delete take the
     * configuration in use instead of the one chosen, and this fails.
     */
    @Test
    public void testImportingYourOwnExportAndAnOldFileThroughTheAutonomyMenu() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        final File[] opened = new File[1];

        SandboxedWindow.with("live-snapshot", copy ->
            opened[0] = copy.withoutTheRetiredSimulate().getFolder(), ui ->
        {
            final File folder = new File(opened[0], "mt779");

            assertTrue(folder.mkdirs(), "precondition: " + folder + " could not be made");

            final File old = new File(folder, "MT-491-autonomy-2.7.4c.json");
            final File exported = new File(folder, "mine.json");

            Files.copy(MT491.toPath(), old.toPath());

            AutonomySession session = ui.getAutonomySession();

            final String inUse = session.getStore().getActiveConfiguration();

            assertNotNull(inUse, "precondition: the frozen railway has no configuration in use");

            final List<String> namesBefore = new ArrayList<>(session.getStore().getConfigurationNames());
            final String mineBefore = session.getStore().getConfiguration(inUse).toString();

            final String mine = "MT-779 mine", older = "MT-779 old";

            List<String> said = clickInTheAutonomyMenu(ui, I18n.t("autosetup.ui.btnExportConfiguration"), exported,
                null);

            assertEquals(said, Collections.<String>emptyList(), "Export said something, where it writes the file quietly: "
                + said);

            assertTrue(exported.isFile(), "Export wrote no file where it was told to");

            assertEquals(SessionImport.detectImportFormat(DiskState.json(exported)),
                SessionImport.ImportFormat.BUNDLE, "what Export wrote is not an exported configuration");

            said = clickInTheAutonomyMenu(ui, I18n.t("autosetup.ui.btnImportConfiguration"), exported, mine);

            session = ui.getAutonomySession();

            assertEquals(said.size(), 1, "importing your own export said more or less than one thing: " + said);

            assertTrue(said.get(0).startsWith(Questions.before(I18n.t("autosetup.ui.infoImported"), "{0}")), "the message does not"
                + " begin as the bundle's \"Imported.\" does: " + said);

            Integer brought = numberIn(said, "autosetup.ui.infoImported", 0);

            assertNotNull(brought, "the message does not say how many names, lengths and settings were brought in: " + said);

            assertEquals(said.get(0), I18n.f("autosetup.ui.infoImported", brought), "the message is not the bundle's own");

            assertTrue(session.getStore().getConfigurationNames().contains(mine), "importing your own export made no"
                + " configuration of the name given: " + session.getStore().getConfigurationNames());

            assertEquals(session.getStore().getActiveConfiguration(), inUse, "importing your own export switched away from "
                + inUse);

            assertEquals(session.getStore().getConfiguration(inUse).toString(), mineBefore, "importing your own export"
                + " changed " + inUse);

            said = clickInTheAutonomyMenu(ui, I18n.t("autosetup.ui.btnImportConfiguration"), old, older);

            session = ui.getAutonomySession();

            assertEquals(said.size(), 1, "importing the old file said more or less than one thing: " + said);

            final String first = said.get(0);

            assertTrue(first.startsWith(Questions.before(I18n.t("autosetup.ui.infoLegacyImported"), "{0}")), "the message does not"
                + " begin \"Named\": " + first);

            Object[] counts = new Object[6];

            for (int which = 0; which < 6; which++)
            {
                counts[which] = numberIn(said, "autosetup.ui.infoLegacyImported", which);

                assertNotNull(counts[which], "the message does not give the count in place " + which + " (squares named,"
                    + " locomotives placed, turning squares, other settings, squares already named, points unmatched): "
                    + first);
            }

            assertEquals(counts[1], Integer.valueOf(4), "the message does not say it placed his four locomotives: " + first);

            assertTrue(first.startsWith(I18n.f("autosetup.ui.infoLegacyImported", counts)), "the message is not the bundle's"
                + " own sentence with its six counts: " + first);

            final String where = I18n.f("autosetup.ui.infoLegacyImportedNotInUse", older, inUse, whereChosen(inUse));

            assertTrue(first.contains(where), "the message does not end by saying which configuration it went into and that "
                + inUse + " is still the one in use: " + first);

            assertEquals(session.getStore().getActiveConfiguration(), inUse, "importing the old file switched away from " + inUse);

            assertEquals(session.getStore().getConfiguration(inUse).toString(), mineBefore, "importing the old file changed "
                + inUse);

            said = clickInTheAutonomyMenu(ui, I18n.t("autosetup.ui.btnImportConfiguration"), old, older);

            session = ui.getAutonomySession();

            final String question = I18n.f("autosetup.ui.confirmImportFillsGaps", older);

            assertTrue(said.stream().anyMatch(message -> message.startsWith(question)), "importing the old file under a name"
                + " already held did not ask \"" + question + "\": " + said);

            assertTrue(said.stream().anyMatch(message -> message.startsWith(
                Questions.before(I18n.t("autosetup.ui.infoLegacyImported"), "{0}")) && message.contains(where)), "after Yes, no message"
                + " says the file went into " + older + " again, with " + inUse + " still in use: " + said);

            for (String chosen : new String[] {mine, older})
            {
                said = clickInTheAutonomyMenu(ui, chosen, null, null);

                assertEquals(said, Collections.<String>emptyList(), "choosing " + chosen + " said something - an error,"
                    + " or a question it should not ask: " + said);

                session = ui.getAutonomySession();

                assertEquals(ui.getActiveDiagramConfiguration(), chosen, chosen + " did not become the configuration"
                    + " in use");

                assertFalse(session.checks().hasBlockingProblems(), chosen + " opened with problems that stop autonomy building it");
            }

            for (String doomed : new String[] {mine, older})
            {
                said = clickInTheAutonomyMenu(ui, I18n.t("autosetup.ui.menuDeleteConfiguration"), null, doomed);

                session = ui.getAutonomySession();

                assertFalse(session.getStore().getConfigurationNames().contains(doomed), "Delete left " + doomed + " in the"
                    + " list: " + said);
            }

            assertEquals(new ArrayList<>(session.getStore().getConfigurationNames()), namesBefore, "after both were deleted"
                + " the configurations are not the ones there were");

            clickInTheAutonomyMenu(ui, inUse, null, null);

            session = ui.getAutonomySession();

            assertEquals(ui.getActiveDiagramConfiguration(), inUse, "choosing " + inUse + " again did not make it the"
                + " one in use");

            assertEquals(session.getStore().getConfiguration(inUse).toString(), mineBefore, "after all that, " + inUse
                + " is not as it was");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * The Import... item of the Configuration menu, clicked once autonomy runs, refuses and says what to do instead:
     * nothing is asked or imported, and the menu opened again grays the submenu that holds it.
     *
     * MUTATION: drop the refusal from Import, or leave the Configuration submenu live while autonomy runs, and this
     * fails.
     */
    @Test
    public void testTheImportItemOpenedAtRestRefusesOnceAutonomyRuns() throws Exception
    {
        final File[] folder = new File[1];

        SandboxedWindow.with("live-snapshot", copy -> folder[0] = copy.getFolder(), ui ->
        {
            final File old = new File(folder[0], "MT-491-autonomy-2.7.4c.json");

            Files.copy(MT491.toPath(), old.toPath());

            AutonomySession session = ui.getAutonomySession();

            final String inUse = session.getStore().getActiveConfiguration();

            final List<String> namesBefore = new ArrayList<>(session.getStore().getConfigurationNames());
            final String before = session.getStore().getConfiguration(inUse).toString();

            final JMenu menu = theAutonomyMenuOpened(ui);

            final JMenuItem importItem = Menus.find(menu, I18n.t("autosetup.ui.btnImportConfiguration"));

            assertNotNull(importItem, "the Autonomy menu has no Import...");
            assertTrue(importItem.isEnabled(), "precondition: Import... is greyed at rest");

            final Object[] dispatched = StandingTrain.dispatchATrain(ui, null);

            assertTrue(ui.getModel().isAutonomyRunning(), "precondition: autonomy does not read busy with "
                + dispatched[0] + " under way");

            List<String> said;

            try (Answering answering = Answering.start(message -> null).choosing(old))
            {
                SwingUtilities.invokeLater(importItem::doClick);

                assertTrue(answering.awaitAsked(1, 30000), "Import... said nothing while autonomy ran");

                Components.settle();

                said = answering.asked();
            }

            assertEquals(said, Collections.singletonList(I18n.t("ui.main.errorNoEditsWhileRunning")), "Import..., clicked"
                + " while autonomy ran, did not refuse with the bundle's sentence and nothing else");

            session = ui.getAutonomySession();

            assertEquals(new ArrayList<>(session.getStore().getConfigurationNames()), namesBefore, "a refused import left a"
                + " configuration behind");

            assertEquals(session.getStore().getConfiguration(inUse).toString(), before, "a refused import changed " + inUse);

            final String its = I18n.f("autosetup.ui.menuConfigurations", inUse);
            final JMenu submenu = Components.find(theAutonomyMenuOpened(ui), JMenu.class,
                item -> its.equals(item.getText()));

            assertNotNull(submenu, "the Autonomy menu has no Configuration submenu while autonomy runs");

            assertFalse(submenu.isEnabled(), "the Configuration submenu, with Import... in it, is live while autonomy runs");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * Clicks an item of the Autonomy menu as the user does, the menu opened first, and answers what it asks: the file,
     * the name at the prompt or the one picked from Delete's list, and the first button of anything else.  Returns
     * every message and question the click showed.
     */
    private static List<String> clickInTheAutonomyMenu(TrainControlUI ui, String text, File file, String name)
        throws Exception
    {
        final JMenuItem item = Menus.find(theAutonomyMenuOpened(ui), text);

        assertNotNull(item, "the Autonomy menu has no \"" + text + "\"");
        assertTrue(item.isEnabled(), "the Autonomy menu's \"" + text + "\" is greyed");

        try (Answering answering = Answering.start(message ->
            I18n.t("autosetup.ui.promptImportName").equals(message)
                || I18n.t("autosetup.ui.promptWhichConfigurationToDelete").equals(message)
                ? Answering.type(name) : null).choosing(file))
        {
            final CountDownLatch done = new CountDownLatch(1);

            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    item.doClick();
                }
                finally
                {
                    done.countDown();
                }
            });

            assertTrue(done.await(180, TimeUnit.SECONDS), "\"" + text + "\" did not finish; showing: " + answering.asked());

            Components.drain(6);

            // The prompts for a name are answered, not said.
            List<String> said = answering.asked();

            said.remove(I18n.t("autosetup.ui.promptImportName"));
            said.remove(I18n.t("autosetup.ui.promptWhichConfigurationToDelete"));

            return said;
        }
    }

    /** The Autonomy menu, filled as it is when it opens. */
    private static JMenu theAutonomyMenuOpened(TrainControlUI ui)
    {
        final JMenu menu = MainWindow.menu(ui, "autosetup.ui.menuAutonomy");

        Components.run(() ->
        {
            for (MenuListener listener : menu.getMenuListeners()) listener.menuSelected(null);
        });

        return menu;
    }

    /**
     * Writing the turns the railway owes during a run leaves a train that turned and has set off again on its path
     * (its locked path records it on its start).
     *
     * MUTATION: write a turn for a train under way, and this fails.
     */
    @Test
    public void testWritingTheTurnsLeavesATrainUnderWayOnItsPath() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final Layout railway = ui.getModel().getAutoLayout();

            final List<Edge> route = StandingTrain.aPathAwayFromASplitSquare(session, railway);

            assertNotNull(route, "precondition: no standing train on a split square whose side has another copy, with a"
                + " path away");

            final Point at = route.get(0).getStart();

            final Locomotive train = at.getCurrentLocomotive();

            Map<String, String> owed = new HashMap<>();

            owed.put(train.getName(), at.getName());

            railway.journeys().restoreReversalsOnArrival(owed);

            final Thread driving = new Thread(() -> railway.executePath(route, train, 30, null),
                "dispatched by the claim");

            driving.setDaemon(true);
            driving.start();

            Settle.until(() -> railway.getActiveLocomotives().containsKey(train) || !driving.isAlive(), 60000);

            Thread.sleep(1000);

            assertTrue(railway.runs().isAlreadyUnderway(train), "precondition: " + train.getName() + " did not get under way");

            final int before = StandingTrain.pointsHeldBy(railway, train);

            assertTrue(before >= 2, "precondition: " + train.getName() + " under way holds " + before + " points");

            TurnsOwed.write(ui);

            assertEquals(StandingTrain.pointsHeldBy(railway, train), before, "writing the turns during a run stood "
                + train.getName() + ", under way from where it turned, on another copy of that square - sweeping it off"
                + " the rest of its path, which then reads free (RLV11-C3)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * A train's arrival after Unload builds no railway: the arrival callback must not ask the model for its railway
     * (`hasAutoLayout` would answer yes about nothing).  The callbacks are fired as the train's thread fires them.
     *
     * MUTATION: ask `getAutoLayout` in the arrival or the departure callback, and this fails.
     */
    @Test
    public void testATrainArrivingAfterUnloadBuildsNoRailway() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();

            final Point standing = firstPoint(railway, point -> point.getCurrentLocomotive() != null);

            assertNotNull(standing, "precondition: no train on his railway");

            final Locomotive train = standing.getCurrentLocomotive();

            final Consumer<Locomotive> arrived = train.getCallback(Layout.CB_ROUTE_END);
            final Consumer<Locomotive> departed = train.getCallback(Layout.CB_ROUTE_START);

            assertTrue(arrived != null && departed != null, "precondition: " + train.getName() + " has no arrival or"
                + " departure callback");

            railway.setMinDelay(0);
            railway.setMaxDelay(0);

            Answering.answeringYes(() -> ui.autonomyLifecycle().unloadAutonomy());

            assertFalse(ui.getModel().hasAutoLayout(), "precondition: Unload left a railway loaded");

            arrived.accept(train);

            assertFalse(ui.getModel().hasAutoLayout(), "a train's arrival after Unload built an empty railway, which"
                + " hasAutoLayout then answers yes about (RLV11-C5)");

            departed.accept(train);

            assertFalse(ui.getModel().hasAutoLayout(), "a train's departure after Unload built an empty railway"
                + " (RLV11-C5)");
        });
    }

    /**
     * Nothing the station labels ask after Unload builds a railway: the label code is run directly, independent of the
     * timing of a posted update.
     *
     * MUTATION: ask `getAutoLayout` in the labels' arrow, their tile lookups or their update, and this fails.
     */
    @Test
    public void testTheStationLabelsBuildNoRailwayAfterUnload() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final Point at = firstPoint(ui.getModel().getAutoLayout(), point -> point.getCurrentLocomotive() != null
                && session.getStationIndex().squareOf(point.getName()) != null);

            assertNotNull(at, "precondition: no train standing on a station");
            final TileKey square = session.getStationIndex().squareOf(at.getName());

            Answering.answeringYes(() -> ui.autonomyLifecycle().unloadAutonomy());

            assertFalse(ui.getModel().hasAutoLayout(), "precondition: Unload left a railway loaded");

            final Object captions = ui.stationCaptions();
            Components.run(() ->
            {
                Reflect.call(captions.getClass(), captions, "updateStationLabels", at);
                Reflect.call(captions.getClass(), captions, "facingArrowOf", at, square);
                ui.stationCaptions().getAutonomyPointForTile(square);
                ui.stationCaptions().getAutonomyOccupantsForTile(square);
            });

            Components.drain(6);

            assertFalse(ui.getModel().hasAutoLayout(), "the station labels, updated after Unload, built an empty"
                + " railway, which hasAutoLayout then answers yes about (RLV10-B1's builder, RLV11-C6)");
        });
    }

    /**
     * Stop Using Autonomy while a declined edit waits writes what the railway owns: the train, the side and road of its
     * tail, the facing of the copy it stands on, and the settings changed since it was built; nothing of the setup's.
     *
     * MUTATION: write no tail or no facing, or none of the settings, prune squares gone or clear a home's facing in
     * that write, and this fails.
     */
    @Test
    public void testAnUnloadWhileAnEditWaitsWritesWhatTheRailwayOwnsAndNothingElse() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final String inUse = session.getStore().getActiveConfiguration();

            final Layout railway = ui.getModel().getAutoLayout();

            Point at = null;

            for (Point p : railway.getPoints())
            {
                if (at != null || p.getCurrentLocomotive() == null || p.getArrivedFrom() == null) continue;

                if (session.getStationIndex().squareOf(p.getName()) == null) continue;

                for (Point q : railway.getPoints())
                {
                    if (q != p && p.isSamePlaceAs(q)) at = p;
                }
            }

            assertNotNull(at, "precondition: no train with a tail on a split square");

            // Given when the snapshot's train has none, so the road claim below always runs.
            if (at.getArrivedAlong() == null)
            {
                for (Edge into : railway.getEdges())
                {
                    if (into.getEnd() == at)
                    {
                        at.setArrivedAlong(Collections.singletonList(into));

                        break;
                    }
                }
            }

            final TileKey square = session.getStationIndex().squareOf(at.getName());

            JSONObject railwaysPoint = null;

            for (Object point : new JSONObject(railway.toJSON()).getJSONArray("points"))
            {
                if (at.getName().equals(((JSONObject) point).optString("name")))
                {
                    railwaysPoint = (JSONObject) point;
                }
            }

            assertTrue(railwaysPoint != null && railwaysPoint.has("arrivedFrom"), "precondition: the railway does not"
                + " write " + at.getName() + "'s side");

            final String side = railwaysPoint.getString("arrivedFrom");
            final Object road = railwaysPoint.opt("arrivedAlong");
            final String facing = session.getStationIndex().facingsAt(square).get(at.getName()) == null ? null
                : session.getStationIndex().facingsAt(square).get(at.getName()).name();

            assertNotNull(facing, "precondition: " + at.getName() + " is a copy with no facing");

            JSONObject configuration = session.getStore().getConfiguration(inUse);
            JSONObject points = configuration.getJSONObject("points");

            JSONObject extras = points.getJSONObject(square.toString());

            extras.remove("arrivedFrom");
            extras.remove("arrivedAlong");
            extras.remove(AutonomyBuilder.FACING);

            final String gone = square.getPage() + ":99,99";

            points.put(gone, new JSONObject().put("priority", 3));

            TileKey other = null;

            for (Point p : railway.getPoints())
            {
                TileKey s = p.isDestination() ? session.getStationIndex().squareOf(p.getName()) : null;

                if (other == null && s != null && !s.equals(square)
                    && (points.optJSONObject(s.toString()) == null || !points.getJSONObject(s.toString()).has("home")))
                {
                    other = s;
                }
            }

            assertNotNull(other, "precondition: no station without a home");

            if (points.optJSONObject(other.toString()) == null) points.put(other.toString(), new JSONObject());

            points.getJSONObject(other.toString()).put(AutonomyBuilder.HOME_FACING, "N");

            final int delayWas = configuration.optJSONObject("globals") == null ? -1
                : configuration.getJSONObject("globals").optInt("maxDelay", -1);

            railway.setMaxDelay(delayWas == 7 ? 8 : 7);

            anEditIsDeclined(ui, true);

            Answering.answeringYes(() -> ui.autonomyLifecycle().unloadAutonomy());

            assertFalse(ui.getModel().hasAutoLayout(), "precondition: Unload left a railway loaded");

            JSONObject after = ui.getAutonomySession().getStore().getConfiguration(inUse);
            JSONObject written = after.getJSONObject("points").getJSONObject(square.toString());

            assertEquals(written.optString("arrivedFrom", null), side, "Stop Using Autonomy while an edit waited did not"
                + " write " + at.getCurrentLocomotive().getName() + "'s tail side on " + square + " (RLV11-C6)");

            assertNotNull(road, "precondition: the railway writes no road for " + at.getName() + ", so the claim about"
                + " the road below would not run");

            assertEquals(String.valueOf(written.opt("arrivedAlong")), String.valueOf(road), "Stop Using Autonomy"
                + " while an edit waited did not write " + at.getCurrentLocomotive().getName() + "'s tail road"
                + " (RLV11-C6)");

            assertEquals(written.optString(AutonomyBuilder.FACING, null), facing, "Stop Using Autonomy while an edit"
                + " waited did not write the facing of the copy " + at.getCurrentLocomotive().getName() + " stands on"
                + " (RLV11-C6)");

            assertTrue(after.getJSONObject("points").has(gone), "Stop Using Autonomy while an edit waited pruned a"
                + " square whose tile is gone - the setup's business, not where the trains stand (RLV11-C6)");

            assertTrue(after.getJSONObject("points").getJSONObject(other.toString()).has(AutonomyBuilder.HOME_FACING),
                "Stop Using Autonomy while an edit waited cleared a home's facing (RLV11-C6)");

            assertEquals(after.optJSONObject("globals") == null ? -1
                : after.getJSONObject("globals").optInt("maxDelay", -1), delayWas == 7 ? 8 : 7, "Stop Using Autonomy"
                + " while an edit waited dropped a setting the railway changed, which every other fold then keeps"
                + " (RSA21-C2)");
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /**
     * A priority written into the configuration and the file but not the running layout, as a declined edit leaves it.
     */
    private static Object[] anEditWaits(TrainControlUI ui, AutonomySession session, String configuration)
        throws Exception
    {
        TileKey square = null;

        TreeSet<String> stations = new TreeSet<>();

        for (Point point : ui.getModel().getAutoLayout().getPoints())
        {
            if (point.isDestination()) stations.add(point.getName());
        }

        for (String station : stations)
        {
            square = session.getStationIndex().squareOf(station);

            if (square != null) break;
        }

        assertNotNull(square, "precondition: no station of his railway has a square");

        Integer was = priorityIn(session, configuration, square);

        final int edit = Integer.valueOf(7).equals(was) ? 8 : 7;

        final TileKey at = square;

        Components.run(() ->
        {
            session.stations().setPointProperty(at, "priority", edit);

            try
            {
                session.getStore().save();
            }
            catch (IOException e)
            {
                throw new IllegalStateException(e);
            }
        });

        assertEquals(priorityIn(session, configuration, square), Integer.valueOf(edit), "precondition: the edit was not"
            + " written into " + configuration);

        return new Object[] {square, edit};
    }

    private static void assertTheEditStands(AutonomySession session, String configuration, Object[] edit, String when)
    {
        assertEquals(priorityIn(session, configuration, (TileKey) edit[0]), edit[1], "the edit waiting in " + configuration
            + " for its rebuild is gone " + when + " - the layout built before it was folded over it (RLV7-C5, RLD4-C3)");
    }

    private static void assertTheConfigurationHasItWhereItSetOff(AutonomySession session, String configuration,
        String[] move)
    {
        TileKey was = session.getStationIndex().squareOf(move[1]);

        assertNotNull(was, "precondition: " + move[1] + " has no square");

        assertTrue(move[0].equals(trainOn(session, configuration, was)), "precondition: "
            + configuration + " does not have " + move[0] + " where it set off, " + move[1] + ", so a rebuild from it"
            + " could not tell a carried train from a rebuilt one (RLV7-C5)");
    }

    private static int squaresPlacing(AutonomySession session, String configuration, String train)
    {
        int count = 0;

        JSONObject points = session.getStore().getConfiguration(configuration).optJSONObject("points");

        if (points == null) return 0;

        for (String square : points.keySet())
        {
            JSONObject extras = points.optJSONObject(square);

            if (extras != null && extras.has(AutonomyBuilder.LOCOMOTIVE)
                && train.equals(extras.getJSONObject(AutonomyBuilder.LOCOMOTIVE).optString("name")))
            {
                count++;
            }
        }

        return count;
    }

    private static String[] moveAStandingTrain(TrainControlUI ui, AutonomySession session)
    {
        return moveATrain(ui, session, point -> true);
    }

    /** The same, for the first standing train whose station is so. */
    private static String[] moveATrain(TrainControlUI ui, AutonomySession session, Predicate<Point> which)
    {
        final Layout railway = ui.getModel().getAutoLayout();

        final Point from = firstPoint(railway, point -> point.getCurrentLocomotive() != null && which.test(point));

        assertNotNull(from, "precondition: no train stands on his railway");

        final Point to = firstPoint(railway, point -> point.isDestination() && point.isActive()
            && point.getCurrentLocomotive() == null && !point.isSamePlaceAs(from)
            && session.getStationIndex().squareOf(point.getName()) != null);

        assertNotNull(to, "precondition: no empty station on his railway");

        final String moved = from.getCurrentLocomotive().getName();

        Components.run(() -> railway.moveLocomotive(moved, to.getName(), false));

        return new String[] {moved, from.getName(), to.getName()};
    }

    private static void assertStandsWhereItWasMoved(TrainControlUI ui, String[] move, String when)
    {
        Layout after = ui.getModel().getAutoLayout();

        Point where = after.getLocomotiveLocation(ui.getModel().getLocByName(move[0]));

        assertNotNull(where, move[0] + " is off the railway " + when);

        assertEquals(where.getName(), move[2], move[0] + ", moved by the run to " + move[2] + ", is back on " + move[1] + " "
            + when + " - the square it stands on reads free");
    }

    /** The configuration the session has active, after asserting the window shows it running. */
    private static String theConfigurationRunning(TrainControlUI ui, AutonomySession session)
    {
        final String inUse = session.getStore().getActiveConfiguration();

        assertEquals(ui.getActiveDiagramConfiguration(), inUse, "precondition: " + inUse + " is not running");

        return inUse;
    }

    /** Imports MT-491's file as a second configuration, asserting `inUse` still runs; the session after the import. */
    private static AutonomySession importASecondConfiguration(TrainControlUI ui, String inUse) throws Exception
    {
        SetupImport.importFromTheMenu(ui, MT491, "MT-491 other");

        final AutonomySession session = ui.getAutonomySession();

        assertTrue(session.getStore().getConfigurationNames().contains("MT-491 other"), "precondition: the import made"
            + " no second configuration");

        assertEquals(ui.getActiveDiagramConfiguration(), inUse, "precondition: the import changed the configuration"
            + " running");

        return session;
    }

    /**
     * An import whose save fails says so once and does not say Imported, from an exported file and from an old one; the
     * configuration is kept in memory, and the next import says Imported again (OB-617).
     *
     * MUTATION: show either message whatever `save()` answered, or the load's failure as well, and this fails.
     */
    @Test
    public void testAnImportThatCannotBeSavedDoesNotSayImported() throws Exception
    {
        if (!System.getProperty("os.name", "").startsWith("Windows")) throw new SkipException(
            "an open file refuses a write only on Windows");

        final File bundle = File.createTempFile("tc-held-import", ".json");

        try
        {
            SandboxedWindow.with("live-snapshot", ui ->
            {
                AutonomySession session = ui.getAutonomySession();

                write(bundle, session.getStore().bundles().exportBundle(
                    session.getStore().getActiveConfiguration()));

                final File setup = setupFile(session);

                final String[] imported = {Questions.before(I18n.t("autosetup.ui.infoImported"), "{0}"),
                    Questions.before(I18n.t("autosetup.ui.infoLegacyImported"), "{0}")};

                final File[] files = {bundle, MT491};

                for (int i = 0; i < files.length; i++)
                {
                    final String opening = imported[i], name = "OB-617 " + i;

                    List<String> said;

                    try (RandomAccessFile held = new RandomAccessFile(setup, "r"))
                    {
                        said = SetupImport.importFromTheMenu(ui, files[i], name);
                    }

                    assertFalse(said.stream().anyMatch(message -> message.startsWith(opening)), "an import that was not"
                        + " saved said it was made: " + said);

                    assertEquals(said.stream().filter(I18n.t("layout.ui.infoSetupKeptUntilSaved")::equals).count(), 1L,
                        "the failed save was not said once: " + said);

                    assertTrue(ui.getAutonomySession().getStore().getConfigurationNames().contains(name), "the import"
                        + " was not kept in memory");

                    said = SetupImport.importFromTheMenu(ui, files[i], name);

                    assertTrue(said.stream().anyMatch(message -> message.startsWith(opening)), "an import that was saved"
                        + " did not say so: " + said);

                    assertTrue(new File(setup.getParentFile(), "configuration-" + name + ".json").isFile(),
                        "the import was not written once the setup was let go");
                }
            });
        }
        finally
        {
            Files.deleteIfExists(bundle.toPath());
        }
    }

    /**
     * A train an old file places, on a square a train facing the other way stood on since, faces the way the file ran
     * it.  An empty square keeps its last occupant's facing, which is no evidence about the train the file puts there.
     *
     * MUTATION: ask the file only where the square has no facing, and this fails.
     */
    @Test
    public void testASecondImportFacesItsTrainTheWayTheFileRanIt() throws Exception
    {
        assertTrue(MT491.isFile(), "precondition: the MT-491 file is not in test/autonomy_formats");

        SandboxedWindow.with("live-snapshot", ui ->
        {
            SetupImport.importFromTheMenu(ui, MT491, "MT-491 facings");

            AutonomySession session = ui.getAutonomySession();

            JSONObject points = session.getStore().getConfiguration("MT-491 facings").getJSONObject("points");

            TileKey square = null;
            String train = null;
            String ran = null;
            String other = null;

            for (TileKey key : session.getReducer().getPoints().keySet())
            {
                JSONObject extras = points.optJSONObject(key.toString());

                if (extras == null || !extras.has(AutonomyBuilder.LOCOMOTIVE) || !extras.has(AutonomyBuilder.FACING)) continue;

                String facing = extras.getString(AutonomyBuilder.FACING);

                for (Object side : session.stations().facingsFor(key).values())
                {
                    if (!String.valueOf(side).equals(facing) && other == null)
                    {
                        square = key;
                        train = extras.getJSONObject(AutonomyBuilder.LOCOMOTIVE).getString("name");
                        ran = facing;
                        other = String.valueOf(side);
                    }
                }

                if (square != null) break;
            }

            assertNotNull(square, "precondition: no train the file placed stands on a square with copies both ways");

            points.getJSONObject(square.toString()).remove(AutonomyBuilder.LOCOMOTIVE);
            points.getJSONObject(square.toString()).put(AutonomyBuilder.FACING, other);

            SetupImport.importFromTheMenu(ui, MT491, "MT-491 facings");

            session = ui.getAutonomySession();

            JSONObject after = session.getStore().getConfiguration("MT-491 facings").getJSONObject("points")
                .getJSONObject(square.toString());

            assertEquals(after.getJSONObject(AutonomyBuilder.LOCOMOTIVE).getString("name"), train, "precondition: the"
                + " second import did not place " + train + " on its square again");

            assertEquals(after.getString(AutonomyBuilder.FACING), ran, "the second import stood " + train + " facing "
                + after.getString(AutonomyBuilder.FACING) + ", the way the square's last occupant faced, where the file"
                + " ran it " + ran + " (RLA2-B3)");
        });
    }

    /**
     * A home the configuration already has for a train is kept, and the message says the file's was not taken: the file
     * gives the train a home at BottomMainB, the configuration has moved it to BottomMainC.
     *
     * MUTATION: start the homes check empty again, or leave the kept homes unsaid, and this fails.
     */
    @Test
    public void testASecondImportKeepsAHomeTheConfigurationHas() throws Exception
    {
        assertTrue(MT298.isFile(), "precondition: the MT-298 file is not in test/autonomy_formats");

        // The locomotive is named from the file: written here, its name reads as a finding's id to the citation census.
        File homed = File.createTempFile("tc-homed-autonomy", ".json");

        final JSONObject file = DiskState.json(MT298);

        String atTunnel = null;

        for (int i = 0; i < file.getJSONArray("points").length(); i++)
        {
            JSONObject point = file.getJSONArray("points").getJSONObject(i);

            if ("Tunnel".equals(point.optString("name")) && point.has("loc"))
            {
                atTunnel = point.getJSONObject("loc").getString("name");
            }
        }

        assertNotNull(atTunnel, "precondition: the MT-298 file places no train at Tunnel");

        final String train = atTunnel;

        boolean given = false;

        for (int i = 0; i < file.getJSONArray("points").length(); i++)
        {
            JSONObject point = file.getJSONArray("points").getJSONObject(i);

            if ("BottomMainB".equals(point.optString("name"))) { point.put("home", train); given = true; }
        }

        assertTrue(given, "precondition: the MT-298 file has no BottomMainB to give a home");

        write(homed, file);

        SandboxedWindow.with("live-snapshot", ui ->
        {
            SetupImport.importFromTheMenu(ui, homed, "MT-298 homes");

            AutonomySession session = ui.getAutonomySession();

            TileKey mainB = null;
            TileKey mainC = null;

            for (TileKey key : session.getStore().getNamedTiles())
            {
                if ("BottomMainB".equals(session.getStore().getPointName(key))) mainB = key;
                if ("BottomMainC".equals(session.getStore().getPointName(key))) mainC = key;
            }

            assertTrue(mainB != null && mainC != null, "precondition: no BottomMainB or BottomMainC on his railway");

            JSONObject points = session.getStore().getConfiguration("MT-298 homes").getJSONObject("points");

            assertEquals(homesOf(points, train), Collections.singletonList(mainB.toString()), "precondition: the first"
                + " import did not give " + train + " its home at BottomMainB");

            points.getJSONObject(mainB.toString()).remove("home");

            if (!points.has(mainC.toString())) points.put(mainC.toString(), new JSONObject());

            points.getJSONObject(mainC.toString()).put("home", train);

            List<String> said = SetupImport.importFromTheMenu(ui, homed, "MT-298 homes");

            session = ui.getAutonomySession();

            points = session.getStore().getConfiguration("MT-298 homes").getJSONObject("points");

            assertEquals(homesOf(points, train), Collections.singletonList(mainC.toString()), "the second import gave "
                + train + " a second home, or took the one the configuration had (RLA-B2)");

            String kept = I18n.f("autosetup.ui.infoLegacyHomesKept",
                WrappingOptionPaneUI.unbroken(train));

            assertTrue(said.stream().anyMatch(message -> message.contains(kept)), "the import did not say it kept the home"
                + " the configuration already had for " + train + " (RLA2-C3): " + said);
        }, ui ->
        {
            if (!homed.delete()) homed.deleteOnExit();
        });
    }

    /**
     * The first square of his railway the old file gives a priority, by the name the file and the setup share, and that
     * priority, or null.
     */
    private static Object[] priorityTheFileCarries(AutonomySession session, File file) throws Exception
    {
        JSONArray points = DiskState.json(file).getJSONArray("points");

        for (int i = 0; i < points.length(); i++)
        {
            JSONObject point = points.getJSONObject(i);

            if (point.optInt("priority", 0) == 0) continue;

            for (TileKey key : session.getStore().getNamedTiles())
            {
                if (point.optString("name").equals(session.getStore().getPointName(key)))
                {
                    return new Object[] {key, Integer.valueOf(point.getInt("priority"))};
                }
            }
        }

        return null;
    }

    /** A station of his railway the old file names with no priority, or null. */
    private static TileKey aStationTheFileGivesNoPriority(AutonomySession session, File file) throws Exception
    {
        JSONArray points = DiskState.json(file).getJSONArray("points");

        Set<String> prioritised = new HashSet<>();

        for (int i = 0; i < points.length(); i++)
        {
            if (points.getJSONObject(i).optInt("priority", 0) != 0) prioritised.add(points.getJSONObject(i).optString("name"));
        }

        for (TileKey key : session.getStore().getNamedTiles())
        {
            String name = session.getStore().getPointName(key);

            if (name != null && !prioritised.contains(name) && session.getStore().isStation(key)) return key;
        }

        return null;
    }

    /** The priority a configuration gives a square, or null where it states none. */
    private static Integer priorityIn(AutonomySession session, String configuration, TileKey square)
    {
        JSONObject point = session.getStore().getConfiguration(configuration).getJSONObject("points")
            .optJSONObject(square.toString());

        return point == null || !point.has("priority") ? null : Integer.valueOf(point.getInt("priority"));
    }

    /** The squares a configuration gives this train as its home. */
    private static List<String> homesOf(JSONObject points, String train)
    {
        List<String> out = new ArrayList<>();

        for (String square : points.keySet())
        {
            JSONObject extras = points.optJSONObject(square);

            if (extras != null && train.equals(extras.optString("home", null))) out.add(square);
        }

        return out;
    }

    /** The locomotives a configuration has standing somewhere. */
    private static Set<String> standingIn(AutonomySession session, String configuration)
    {
        Set<String> out = new TreeSet<>();

        JSONObject points = session.getStore().getConfiguration(configuration).optJSONObject("points");

        if (points == null) return out;

        for (String square : points.keySet())
        {
            JSONObject extras = points.optJSONObject(square);

            if (extras != null && extras.has(AutonomyBuilder.LOCOMOTIVE))
            {
                out.add(extras.getJSONObject(AutonomyBuilder.LOCOMOTIVE).optString("name"));
            }
        }

        return out;
    }

    // ---------------------------------------------------------------- what it said

    /** The locomotives the import's message says it placed - its {1} - or null where no message is the import's. */
    private static Integer placedIn(List<String> said)
    {
        return numberIn(said, "autosetup.ui.infoLegacyImported", 1);
    }

    /**
     * The number a sentence of the bundle says in one of its places {n}, read from the first message holding it, or
     * null.
     */
    private static Integer numberIn(List<String> said, String key, int which)
    {
        String template = I18n.t(key);

        StringBuilder regex = new StringBuilder();

        Matcher slot = Pattern.compile("\\{(\\d)\\}").matcher(template);

        int from = 0;
        int placedGroup = -1;
        int group = 0;

        while (slot.find())
        {
            regex.append(Pattern.quote(template.substring(from, slot.start())));
            regex.append("([0-9.,\\u00a0]+)");

            group++;

            if (String.valueOf(which).equals(slot.group(1))) placedGroup = group;

            from = slot.end();
        }

        regex.append(Pattern.quote(template.substring(from)));

        Pattern pattern = Pattern.compile(regex.toString(), Pattern.DOTALL);

        for (String message : said)
        {
            Matcher m = pattern.matcher(message);

            if (m.find() && placedGroup > 0) return Integer.valueOf(m.group(placedGroup).replaceAll("[^0-9]", ""));
        }

        return null;
    }

    /** The number a counted sentence says, in whichever form the number took (`I18n.countForm`) - or null where none does. */
    private static Integer countIn(List<String> said, String key)
    {
        for (String form : new String[] {"", "One", "Few"})
        {
            Integer n = numberIn(said, key + form, 0);

            if (n != null) return n;
        }

        return null;
    }

    /** The last of these entries that starts with a line, or null. */
    private static String lastStartingWith(List<String> entries, String line)
    {
        String found = null;

        for (String entry : entries)
        {
            if (entry.equals(line) || entry.startsWith(line + "\n")) found = entry;
        }

        return found;
    }

    /** The lines of the import's list of old points that shared a square, in a log. */
    private static int sharedLinesIn(String log)
    {
        String line = I18n.t("autosetup.ui.importSharedSquareLine");

        String regex = "(?m)^  " + Pattern.quote(line.substring(0, line.indexOf("{0}"))) + ".+"
            + Pattern.quote(line.substring(line.indexOf("{0}") + 3, line.indexOf("{1}"))) + ".+"
            + Pattern.quote(line.substring(line.indexOf("{1}") + 3)) + "$";

        Matcher m = Pattern.compile(regex).matcher(log);

        int lines = 0;

        while (m.find()) lines++;

        return lines;
    }

    /** The text of a sentence after a placeholder, up to its first full stop or comma. */
    private static String between(String sentence, String placeholder)
    {
        String after = sentence.substring(sentence.indexOf(placeholder) + placeholder.length());

        int stop = after.indexOf(',');

        return (stop > 0 ? after.substring(0, stop) : after).trim();
    }

    /** The diagram's directions, as the setup holds them. */
    private static String directionsHeld(AutonomySession session)
    {
        return String.valueOf(session.edits().snapshotSetup().getJSONObject("shared").opt("tileDirections"));
    }

    /** A square's maximum train length in the configuration in use, 0 for none. */
    private static int maxOf(AutonomySession session, TileKey square)
    {
        Object value = session.stations().getPointProperty(square, "maxTrainLength");

        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    /** Where the Autonomy menu offers the configurations to choose from, as its labels read with this one chosen. */
    private static String whereChosen(String chosen)
    {
        return I18n.t("autosetup.ui.menuAutonomy") + " > " + I18n.f("autosetup.ui.menuConfigurations", chosen);
    }

    /** A configuration, the names of all of them, and the setup on disk. */
    private static List<String> setupNow(AutonomySession session, String configuration) throws Exception
    {
        return Arrays.asList(session.getStore().getConfiguration(configuration).toString(),
            session.getStore().getConfigurationNames().toString(), setupOnDisk(session).toString());
    }

    /** All of that still stands; `changed` says what it means that the configuration does not. */
    private static void assertTheSetupIs(List<String> before, AutonomySession session, String configuration,
        String changed)
        throws Exception
    {
        final List<String> now = setupNow(session, configuration);

        assertEquals(now.get(0), before.get(0), changed);
        assertEquals(now.get(1), before.get(1), "an import refused left a configuration behind");
        assertEquals(now.get(2), before.get(2), "an import refused changed the setup on disk");
    }

    /** The setup file as the store last saved it - what the next start reads. */
    private static JSONObject setupOnDisk(AutonomySession session) throws Exception
    {
        return DiskState.json(setupFile(session));
    }

    private static File setupFile(AutonomySession session)
    {
        return Reflect.call(session.getStore().getClass(), session.getStore(), "setupFile");
    }

    private static void write(File file, JSONObject content) throws IOException
    {
        Files.write(file.toPath(), content.toString().getBytes(StandardCharsets.UTF_8));
    }

    // ---------------------------------------------------------------- the log

    /**
     * A train the run moved onto a station is still on it after that station is renamed from the diagram's setup menu:
     * the rebuild puts each train back by the name the rename gave its Point.
     *
     * MUTATION: put the trains back at the door by the names recorded alone, and this fails.
     */
    @Test
    public void testARenameAfterARunKeepsTheTrainOnTheStation() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            final String[] move = moveAStandingTrain(ui, session);

            final TileKey square = session.getStationIndex().squareOf(move[2]);

            assertNotNull(square, "precondition: " + move[2] + " is no square of the diagram");

            final Object before = ui.getModel().getAutoLayout();

            final String renamed = "RSA4 renamed station";

            Components.run(() ->
            {
                session.stations().setPointName(square, renamed);

                ui.rebuildRunningLayoutFromSetup(true, null);
            });

            assertTrue(ui.getModel().getAutoLayout() != before, "precondition: the rename rebuilt nothing");

            Point where = ui.getModel().getAutoLayout().getLocomotiveLocation(
                ui.getModel().getLocByName(move[0]));

            assertNotNull(where, move[0] + " is off the railway after its station was renamed (RSA4-A1)");

            assertEquals(ui.getAutonomySession().getStationIndex().squareOf(where.getName()), square, move[0]
                + ", moved by the run to " + move[2] + ", is on " + where.getName() + " once that station was renamed "
                + renamed + " - where the setup last had it, the station it stands on reading free (RSA4-A1)");

            assertTrue(where.getName().startsWith(renamed), move[0] + " is on " + where.getName() + ", not the renamed"
                + " copy of " + move[2]);
        });
    }

    /**
     * Clear empties the timetable the configuration keeps as well as the one running, at once: the fold keeps the
     * entries of a page ticked out of autonomy.
     *
     * MUTATION: clear the running timetable alone, and this fails.
     */
    @Test
    public void testClearEmptiesTheTimetableTheConfigurationKeeps() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            String kept = session.fold().getGlobal("timetable");

            assertTrue(kept != null && new JSONArray(kept).length() > 0, "precondition: his railway keeps no"
                + " timetable: " + kept);

            try (Answering answering = Answering.start(question -> null))
            {
                Components.run(ui.timetableTab()::clearTimetable);

                Settle.until(() -> ui.getModel().getAutoLayout().getTimetable().isEmpty(), 10000);

                assertTrue(ui.getModel().getAutoLayout().getTimetable().isEmpty(), "precondition: Clear did not clear the"
                    + " running timetable; asked: " + answering.asked());

                Components.drain(6);

                String after = session.fold().getGlobal("timetable");

                assertTrue(after == null || new JSONArray(after).length() == 0, "Clear left the timetable the"
                    + " configuration keeps, which comes back with a page ticked out of autonomy (RSA5-C1): " + after);
            }
        });
    }

    /**
     * The configuration in the folder's own file, which the next start reads, has the moved train where it was moved.
     */
    private static void assertTheFileHasItWhereItWasMoved(File folder, String configuration, AutonomySession naming,
        String[] move, String when) throws Exception
    {
        AutonomyCompanionStore onDisk = new AutonomyCompanionStore(folder);

        onDisk.load();

        TileKey to = naming.getStationIndex().squareOf(move[2]);

        assertNotNull(to, "precondition: " + move[2] + " has no square");

        JSONObject points = onDisk.getConfiguration(configuration) == null ? null
            : onDisk.getConfiguration(configuration).optJSONObject("points");

        JSONObject extras = points == null ? null : points.optJSONObject(to.toString());

        assertTrue(extras != null && extras.has(AutonomyBuilder.LOCOMOTIVE)
            && move[0].equals(extras.getJSONObject(AutonomyBuilder.LOCOMOTIVE).optString("name")), "the file the next"
            + " start reads does not have " + move[0] + " where the run left it, " + move[2] + ", " + when + " - it"
            + " stands where it set off there, and the square it stands on reads free");
    }

    /** A copy of a railway's folder, in a temporary folder of its own, for a test that needs another railway. */
    private static File aCopyOf(File folder) throws IOException
    {
        final Path from = folder.toPath();
        final Path to = Files.createTempDirectory("tc-another-railway");

        try (Stream<Path> walk = Files.walk(from))
        {
            for (Path each : (Iterable<Path>) walk::iterator)
            {
                Path target = to.resolve(from.relativize(each).toString());

                if (Files.isDirectory(each)) Files.createDirectories(target);
                else Files.copy(each, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }

        return to.toFile();
    }

    /** Deletes a copy `aCopyOf` made. */
    private static void deleteTheCopy(File copy)
    {
        if (copy == null || !copy.exists()) return;

        try (Stream<Path> walk = Files.walk(copy.toPath()))
        {
            walk.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
        catch (IOException e)
        {
            // a temporary folder left behind is the system's to clear
        }
    }

    /**
     * Layouts > Delete Current Page leaves nothing of the page in the file the next start reads (MT-176: "The deleted
     * page's settings must stay gone"): the fold behind the reset after it must not write the page's trains and its
     * stations' lengths, priorities and homes back under its name.
     *
     * MUTATION: delete the page in the store without marking the session's pages stale, and this fails.
     */
    @Test
    public void testADeletedPageLeavesNothingBehindInTheFile() throws Exception
    {
        final File[] folder = new File[1];

        SandboxedWindow.with("live-snapshot", copy -> folder[0] = copy.getFolder(), ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            final String inUse = session.getStore().getActiveConfiguration();

            final String going = "2 - Bottom";

            assertTrue(onThePage(session.getStore().getConfiguration(inUse), going) > 0, "precondition: " + inUse
                + " holds nothing on " + going);

            final Layout railway = ui.getModel().getAutoLayout();

            final Predicate<Point> stays = point -> point.getSquare() != null && !point.getSquare().startsWith(going
                + ":");

            final Point from = firstPoint(railway, point -> stays.test(point) && point.getCurrentLocomotive() != null);

            assertNotNull(from, "precondition: no train stands off " + going);

            final Point to = firstPoint(railway, point -> stays.test(point) && point.isDestination() && point.isActive()
                && point.getCurrentLocomotive() == null && !point.isSamePlaceAs(from)
                && session.getStationIndex().squareOf(point.getName()) != null);

            assertNotNull(to, "precondition: no empty station off " + going);

            final String moved = from.getCurrentLocomotive().getName();
            final String toName = to.getName();
            final TileKey toSquare = session.getStationIndex().squareOf(toName);
            assertTrue(Components.onTheEventThread(() -> railway.moveLocomotive(moved, toName, false)), "precondition:"
                + " " + moved + " was not moved to " + toName);

            List<Edge> path = null;
            Locomotive driving = null;

            for (Point p : railway.getPoints())
            {
                if (path != null || p.getCurrentLocomotive() == null) continue;

                List<List<Edge>> paths = railway.getPossiblePaths(p.getCurrentLocomotive(), false);

                if (paths != null && !paths.isEmpty())
                {
                    path = paths.get(0);
                    driving = p.getCurrentLocomotive();
                }
            }

            assertNotNull(path, "precondition: no train on the railway has a path to capture");

            final TimetablePath entry = new TimetablePath(driving, path, 0L);

            Components.run(() -> railway.getTimetable().add(entry));

            final int entries = railway.getTimetable().size();

            final JComboBox<?> pages = MainWindow.part(ui, "LayoutList");

            Components.run(() -> pages.setSelectedItem(going));

            assertEquals(String.valueOf(pages.getSelectedItem()), going, "precondition: " + going + " is not the page"
                + " shown");

            try (Answering answering = Answering.start(question -> null))
            {
                Components.run(() -> MainWindow.press(ui, "deleteLayoutMenuItemActionPerformed"));

                Settle.until(() -> !ui.getModel().getLayoutList().contains(going), 30000);

                Components.drain(10);

                assertFalse(ui.getModel().getLayoutList().contains(going), "precondition: " + going + " was not"
                    + " deleted: " + answering.asked());

                final AutonomyCompanionStore onDisk = new AutonomyCompanionStore(folder[0]);

                onDisk.load();

                assertEquals(onThePage(onDisk.getConfiguration(inUse), going), 0, "the file the next start reads still"
                    + " holds "
                    + going + "'s trains and settings after the page was deleted - the fold behind the reset wrote"
                    + " them back (RSA22-C2, MT-176)");

                assertTrue(moved.equals(trainOn(onDisk.getConfiguration(inUse), toSquare)), "the file the next"
                    + " start reads does not have " + moved + " where the run left it, " + toSquare + ", after a page was"
                    + " deleted (RSA23-C3)");

                JSONObject globals = onDisk.getConfiguration(inUse).optJSONObject("globals");

                assertEquals(globals == null || !globals.has("timetable") ? 0 : globals.getJSONArray("timetable").length(),
                    entries, "the file the next start reads lost the timetable the run captured after a page was deleted"
                    + " (RSA23-C3)");
            }
        }, testTheImportDoorReadsAnOldFile::leaveItAtRest);
    }

    /** How many squares of a configuration are on the page by that name. */
    private static int onThePage(JSONObject configuration, String page)
    {
        JSONObject points = configuration == null ? null : configuration.optJSONObject("points");

        int count = 0;

        if (points != null)
        {
            for (String key : points.keySet())
            {
                if (key.startsWith(page + ":")) count++;
            }
        }

        return count;
    }

    /** Rebuilds the track diagram without bringing its tab forward. */
    private static void redraw(TrainControlUI ui)
    {
        Components.run(() -> MainWindow.call(ui, "initializeTrackDiagram", false));
    }
}
