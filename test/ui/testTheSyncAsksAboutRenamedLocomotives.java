    /**
     * Apply's rename on a loaded railway reaches the autonomy locomotive list and the layout's own watchers: the card
     * of the locomotive in the list names it by the new name, and the layout tells what watches it that something
     * changed.  The station caption it stands at is read too, though the setup's own repair also posts that refresh.
     *
     * MUTATION: in `ManualSync.renamed`, leave out `ui.repaintAutoLocList(false)` or `model.getAutoLayout().refreshUI()`;
     * each fails its own assertion.
     */
package ui;

import org.traincontrol.util.Preference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AskingWindows;
import support.Components;
import support.OwnClipboard;
import support.Reflect;
import support.Scenario;
import support.SettingsWindow;
import support.Settle;
import support.SyncTable;
import support.StandInStation;
import support.StationRig;
import static ui.testTheSyncSaysWhenPartOfTheDataWasNotRead.autonomyBody;
import static ui.testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded;

/**
 * A pressed Sync asks about locomotives the Central Station holds under another name at the same address, once, as
 * it starts, so the sync reads them under their new names and no second sync is needed (FR-220): the separate Check
 * for Renamed Locomotives is gone.  Through the real window against a stand-in CS3, whose MM2 locomotive at address 10
 * is "BR 10 001".
 *
 * @author Adam
 */
public class testTheSyncAsksAboutRenamedLocomotives
{
    private static final String INFO = "{\"softwareVersion\":\"2.6.1 (Build 3)\"}";

    /** The fixture's name for the MM2 locomotive at address 10. */
    private static final String STATION_NAME = "BR 10 001";

    /** The fixture's MM2 locomotive at address 3. */
    private static final String AT_3 = "BR 103 137-6";

    /**
     * A pressed sync that finds a locomotive held here under another name shows it once in the table, whose Apply says
     * the rename; Apply renames it, the sync adds no copy under the station's name, and no second sync follows (the
     * device file is read once per sync).
     *
     * MUTATION: in `ManualSync.askAndApply`, return `new int[0]` before the table, and nothing is asked.
     */
    @Test(timeOut = 180000)
    public void testASyncThatFindsARenameAsksOnceAndRenames() throws Exception
    {
        final String old = "FR-220 old name";

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            // The start-up sync may have read the station already: then its locomotive is the one renamed here
            if (rig.model.getLocByName(STATION_NAME) == null) rig.model.newMM2Locomotive(old, 10);
            else rig.model.renameLoc(STATION_NAME, old);

            int syncs = rig.station.requests("/config/geraet.vrs");

            pressSync(rig, ui, SyncTable.answer(old, "RENAME"), m -> Answering.pressAt(0),
                testTheSyncAsksAboutRenamedLocomotives::saidDone);

            assertEquals(rowsFor(old).size(), 1, "the rename was not in one table: " + tables.size());
            assertEquals(text(rowsFor(old).get(0), old, "RENAME"), I18n.f("sync.ui.rename", old, STATION_NAME),
                "Apply does not say the rename");

            assertNotNull(rig.model.getLocByName(STATION_NAME), "Apply did not rename " + old + " to " + STATION_NAME);
            assertNull(rig.model.getLocByName(old), old + " is still there beside the renamed locomotive");

            assertEquals(rig.model.getLocList().stream().filter(STATION_NAME::equals).count(), 1L,
                "the sync added a copy under the station's name");

            assertEquals(rig.station.requests("/config/geraet.vrs") - syncs, 1, "a second sync ran after the rename");
        });
    }

    /**
     * Renaming onto a name another locomotive holds says in its row what it deletes, and Apply asks once, in the delete
     * door's own question led by the rename it is for: it counts the routes that lose their commands and starts on No,
     * and No keeps both locomotives and the route's command.
     *
     * MUTATION: in `ManualSync.renamed`, delete without the question (`deleteLocAlreadyAsked`), or keep nothing
     * after the delete question's No.
     */
    @Test(timeOut = 180000)
    public void testARenameOntoAHeldNameAsksTheDeleteQuestionOnce() throws Exception
    {
        final String old = "D137 old";
        final String route = "D137 route";
        final String no = String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[1]);

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            rig.model.newMM2Locomotive(old, 10);

            if (rig.model.getLocByName(STATION_NAME) == null) rig.model.newMM2Locomotive(STATION_NAME, 10);

            List<RouteCommand> commands = new ArrayList<>(Collections.singletonList(
                RouteCommand.RouteCommandFunction(STATION_NAME, 1, true)));

            rig.model.newRoute(route, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

            List<Answering.Question> asked = new ArrayList<>();

            pressSync(rig, ui, SyncTable.answer(old, "RENAME"), m -> m != null && m.contains(old) ? Answering.press(no)
                : Answering.pressAt(0), answering ->
                {
                    asked.clear();

                    for (Answering.Question q : answering.questions())
                    {
                        if (q.message != null && q.message.contains(old)) asked.add(q);
                    }

                    return !asked.isEmpty();
                });

            assertEquals(asked.size(), 1, "renaming onto a held name asked other than once: " + asked.size());
            assertEquals(Components.onTheEventThread(() -> rowsFor(old).get(0).in(old, "deletes", javax.swing.JLabel.class)
                .getText()), I18n.f("sync.ui.deletes", STATION_NAME, "MM2 10"), "the row does not say what the rename deletes");

            assertTrue(asked.get(0).message.contains(I18n.f("ui.confirmDeleteFromDatabaseWithRoutesOne",
                STATION_NAME, 1)), "the question does not count the route that loses its command: "
                + asked.get(0).message);

            assertTrue(asked.get(0).message.contains(I18n.f("loc.ui.confirmRenameOntoLocomotive", old,
                STATION_NAME)), "the question does not say the rename it deletes for: " + asked.get(0).message);

            assertEquals(asked.get(0).startsOn, no, "the question does not start on No");

            assertNotNull(rig.model.getLocByName(old), "No took away " + old);
            assertNotNull(rig.model.getLocByName(STATION_NAME), "No deleted " + STATION_NAME);

            assertTrue(rig.model.getRoute(route).commandsDrive(STATION_NAME), "No took the route's command for "
                + STATION_NAME);

            assertEquals(rig.model.getLocByName(old).getDeclinedStationName(), STATION_NAME, "No to the delete question"
                + " was not kept");
        });
    }

    /**
     * The rename read waits on the station behind the busy sign, off the event thread (OB-475): Sync pressed in the
     * Locomotive Database window, while a slow station holds back its locomotive list the window still answers, with
     * the busy sign up over the window that asked, and once the list arrives the sync goes on and ends.
     *
     * MUTATION: in `TrainControlUI.doSync`, call `pressedSync(c, answered)` on the event thread, just before the worker
     * starts, instead of inside it; or, in `ManualSync.readBehindTheSpinner`, show the busy sign over `ui`.
     */
    @Test(timeOut = 180000)
    public void testTheRenameReadLeavesTheWindowFreeWhileTheStationIsSlow() throws Exception
    {
        final CountDownLatch asked = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicBoolean holding = new AtomicBoolean();
        inAWindow(holdingTheRenameRead(asked, release, holding), (rig, ui) ->
        {
            rig.model.setNetworkCommState(true);

            SwingUtilities.invokeAndWait(() -> Reflect.call(TrainControlUI.class, ui, "showLocSelector", false));

            java.awt.Window database = ui.getLocSelector();

            assertTrue(Components.waitFor(() -> Components.onTheEventThread(database::isShowing), 10000),
                "precondition: the Locomotive Database window did not open");

            holding.set(true);

            try (Answering answering = Answering.start(m -> Answering.pressAt(0));
                SyncTable table = SyncTable.answering(SyncTable.answer()))
            {
                SwingUtilities.invokeLater(() -> ui.doSync(database));

                assertTrue(asked.await(60, TimeUnit.SECONDS), "the sync did not read the station's locomotives");

                List<String> signs = Components.busySignsIfAnswering(3000);

                assertNotNull(signs, "the window froze while the rename read waited on the station");
                assertFalse(signs.isEmpty(), "no busy sign showed while the rename read waited on the station");

                assertTrue(Components.onTheEventThread(() -> java.util.Arrays.stream(java.awt.Window.getWindows())
                    .anyMatch(w -> w instanceof org.traincontrol.gui.widgets.BusyDialog && w.isShowing()
                    && w.getOwner() == database)), "the rename read's busy sign is not over the Locomotive Database"
                    + " window");

                release.countDown();

                assertTrue(Components.waitFor(() -> saidDone(answering), 60000), "the sync did not end once the list"
                    + " arrived: " + answering.asked());

                assertTrue(syncEnded(ui), "a sync never ended");
            }
            finally
            {
                release.countDown();

                SwingUtilities.invokeAndWait(() -> database.setVisible(false));
            }
        });
    }

    /**
     * A rename read the station answers with something unreadable is logged and takes its busy sign down, and the sync
     * goes on and ends: a sign left up is a modal window nothing closes.
     *
     * MUTATION: in `ManualSync.readBehindTheSpinner`, take out the `finally` that closes the busy sign.
     */
    @Test(timeOut = 180000)
    public void testAFailedRenameReadTakesItsBusySignDown() throws Exception
    {
        final AtomicBoolean failing = new AtomicBoolean();
        final BiFunction<String, Integer, byte[]> cs3 = StandInStation.cs3("260", INFO);

        inAWindow((path, n) -> "/app/api/locos".equals(path) && failing.getAndSet(false)
            ? "<html>not json</html>".getBytes(java.nio.charset.StandardCharsets.UTF_8) : cs3.apply(path, n), (rig, ui) ->
        {
            rig.model.setNetworkCommState(true);
            failing.set(true);

            try (Answering answering = Answering.start(m -> Answering.pressAt(0));
                SyncTable table = SyncTable.answering(SyncTable.answer()))
            {
                SwingUtilities.invokeLater(() -> ui.doSync(ui));

                assertTrue(Components.waitFor(() -> saidDone(answering), 60000), "the sync did not end after the rename"
                    + " read failed: " + answering.asked());

                assertFalse(failing.get(), "precondition: the rename read was not answered unreadably");
                assertTrue(table.shown().isEmpty(), "a table opened after the rename read failed");

                assertTrue(Components.waitFor(() -> new ArrayList<>().equals(Components.busySignsIfAnswering(3000)),
                    30000), "a busy sign stayed up after the rename read failed");
            }
        });
    }

    /**
     * A rename answered in the table that the setup cannot write, its configuration file held, rejects the whole sync
     * (OB-537): a warning under the Sync's title names the configuration, Retry first; Cancel takes nothing, the name
     * and the file as they were and no summary.  Retry while held says it again; Retry once it is let go renames, writes
     * the new name and ends in the summary.  A record a rename made elsewhere left unsaid is not said at the next Sync.
     *
     * MUTATION: in `ManualSync.apply`, leave out the `setupTakesLocomotiveEdits` line; or, there, the `forgetUnrepaired()`
     * call; each fails its own assertion.
     */
    @Test(timeOut = 240000)
    public void testARenameTheHeldSetupCannotTakeRejectsTheSync() throws Exception
    {
        final String old = "RV2 held old", stray = "RV2 stray";
        final String key = I18n.t("loc.ui.renameSetupNotUpdated");
        final String start = key.substring(key.indexOf("{1}") + 3, key.indexOf("{0}"));
        final String line = heldRefusal();
        final String retry = I18n.t("loc.ui.renameSetupRetry");
        final AtomicInteger said = new AtomicInteger();

        inAWindow(Files.createTempDirectory("tc-sync-renames").toFile(), StandInStation.cs3("260", INFO),
            Scenario.folderFor("live-snapshot"), (rig, ui) ->
        {
            assertTrue(rig.model.syncWithCS2() >= 0, "precondition: the sync that imports the fixtures failed");
            renamedHere(rig, old);
            List<Boolean> unchanged = new java.util.concurrent.CopyOnWriteArrayList<>();
            java.io.File file = new java.io.File(ui.localLayoutPath(), "config/autonomy/configuration-Main.json");
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            Files.write(file.toPath(), text.replace("\"EN57-947\"", "\"" + old + "\"").getBytes(StandardCharsets.UTF_8));
            byte[] before = Files.readAllBytes(file.toPath());
            noSetupBuilt(ui);

            List<Answering.Question> asked;
            try (Holding held = new Holding(new java.io.File[] {file}))
            {
                asked = pressSync(rig, ui, SyncTable.answer(old, "RENAME"), m -> m.contains(line)
                    ? Answering.press(I18n.t("ui.cancel")) : Answering.pressAt(0),
                    a -> a.asked().stream().anyMatch(m -> m.contains(line)));
            }
            Answering.Question warning = said(asked, line);
            assertEquals(warning.title, I18n.t("sync.ui.title"), "not under the Sync's title");
            assertEquals(warning.buttons, Arrays.asList(retry, I18n.t("ui.cancel")), "the buttons");
            assertTrue(rig.model.getLocByName(old) != null && rig.model.getLocByName(STATION_NAME) == null,
                "the rejected sync renamed " + old);
            assertEquals(Files.readAllBytes(file.toPath()), before, "the rejected sync reached the setup");
            assertFalse(asked.stream().anyMatch(q -> q.message != null && q.message.startsWith(
                I18n.t("ui.infoSyncComplete"))), "the rejected sync ran");

            try (Holding held = new Holding(new java.io.File[] {file}))
            {
                asked = pressSync(rig, ui, SyncTable.answer(old, "RENAME"), m ->
                {
                    if (!m.contains(line)) return Answering.pressAt(0);
                    unchanged.add(rig.model.getLocByName(old) != null);
                    try
                    {
                        if (said.incrementAndGet() == 2) held.close();
                    }
                    catch (java.io.IOException e)
                    {
                        throw new java.io.UncheckedIOException(e);
                    }
                    return Answering.press(retry);
                }, testTheSyncAsksAboutRenamedLocomotives::saidDone);
            }
            assertEquals(unchanged, Arrays.asList(true, true), "not said, nothing taken, at the Sync and the Retry that"
                + " met the file still held");
            assertNotNull(rig.model.getLocByName(STATION_NAME), "Retry did not rename " + old);
            String after = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            assertTrue(after.contains("\"" + STATION_NAME + "\"") && !after.contains("\"" + old + "\""),
                "Retry did not write the new name");
            assertTrue(said(asked, I18n.t("ui.infoSyncComplete")).message.contains(I18n.f("ui.infoSyncRenamed", 1)),
                "the summary does not say the rename");
            java.io.File[] files = new java.io.File[] {file};

            // A rename no door said leaves its record; the next Sync's rename says nothing of it
            rig.model.newMM2Locomotive(stray, 77);
            try (Holding held = new Holding(files))
            {
                rig.model.renameLoc(stray, stray + " renamed");
            }
            assertFalse(((java.util.Collection<?>) Reflect.get(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
                ui.autonomyLifecycle(), "unrepaired")).isEmpty(), "precondition: the held rename left no record");
            renamedHere(rig, old);
            asked = pressSync(rig, ui, SyncTable.answer(old, "RENAME"), m -> Answering.pressAt(m.contains(start) ? 1
                : 0), testTheSyncAsksAboutRenamedLocomotives::saidDone);
            assertNotNull(rig.model.getLocByName(STATION_NAME), "precondition: the last table did not rename " + old);
            assertFalse(asked.stream().anyMatch(q -> q.message != null && q.message.contains(start)), "a record left"
                + " elsewhere was said at this Sync: " + asked.stream().map(q -> q.message).collect(
                java.util.stream.Collectors.toList()));
        });
    }

    /**
     * A table rename onto a held name, its delete to be answered Yes, that the setup cannot write, no session open as
     * the door begins, rejects the sync before the delete is asked, naming the configuration (OB-537); Retry once the
     * file is let go writes the deletion before the rename, so the deleted locomotive's place goes and the renamed one
     * keeps its home and timetable row.
     *
     * MUTATION: in `ManualSync.apply`, leave out the `setupTakesLocomotiveEdits` line; and this fails.
     */
    @Test(timeOut = 240000)
    public void testARenameOntoAHeldNameTheSetupCannotTakeRetriesTheDeleteFirst() throws Exception
    {
        final String old = "RV2 onto held", yes = String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]);
        final String start = heldRefusal();
        final List<String> said = new java.util.concurrent.CopyOnWriteArrayList<>();
        final List<Boolean> unchanged = new java.util.concurrent.CopyOnWriteArrayList<>();
        final List<byte[]> whileHeld = new java.util.concurrent.CopyOnWriteArrayList<>();

        inAWindow(Files.createTempDirectory("tc-sync-renames").toFile(), StandInStation.cs3("260", INFO),
            Scenario.folderFor("live-snapshot"), (rig, ui) ->
        {
            java.io.File file = new java.io.File(ui.localLayoutPath(), "config/autonomy/configuration-Main.json");
            assertTrue(rig.model.syncWithCS2() >= 0, "precondition: the sync that imports the fixtures failed");
            renamedHere(rig, old);
            if (rig.model.getLocByName(STATION_NAME) == null) rig.model.newMM2Locomotive(STATION_NAME, 10);

            // The doomed locomotive takes the train placed and homed at 1 - Main:20,12; the renamed one takes the train
            // homed at 20,13 with the timetable row
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            Files.write(file.toPath(), text.replace("\"75 407 DB\"", "\"" + STATION_NAME + "\"")
                .replace("\"EN57-947\"", "\"" + old + "\"").getBytes(StandardCharsets.UTF_8));
            byte[] before = Files.readAllBytes(file.toPath());
            noSetupBuilt(ui);

            try (Holding held = new Holding(new java.io.File[] {file}))
            {
                pressSync(rig, ui, SyncTable.answer(old, "RENAME"), m ->
                {
                    if (!m.contains(start)) return m.contains(old) ? Answering.press(yes) : Answering.pressAt(0);
                    said.add(m);
                    unchanged.add(rig.model.getLocByName(old) != null && rig.model.getLocByName(STATION_NAME) != null);
                    try
                    {
                        whileHeld.add(Files.readAllBytes(file.toPath()));
                        held.close();
                    }
                    catch (java.io.IOException e)
                    {
                        throw new java.io.UncheckedIOException(e);
                    }
                    return Answering.pressAt(0);
                }, a -> a.asked().stream().anyMatch(m -> m.contains(start)));
            }

            assertNull(rig.model.getLocByName(old), "precondition: the table did not rename " + old);
            assertEquals(said, Arrays.asList(start), "not said once, naming the configuration, then Retry written");
            assertEquals(unchanged, Arrays.asList(true), "something was renamed or deleted before the warning");
            assertEquals(whileHeld.get(0), before, "the held configuration was written");

            org.json.JSONObject after = new org.json.JSONObject(new String(Files.readAllBytes(file.toPath()),
                StandardCharsets.UTF_8));
            org.json.JSONObject points = after.getJSONObject("points");
            assertFalse(points.getJSONObject("1 - Main:20,12").has("loc") || points.getJSONObject("1 - Main:20,12")
                .has("home"), "the deleted locomotive's place survived Retry: " + points.getJSONObject("1 - Main:20,12"));
            assertEquals(points.getJSONObject("1 - Main:20,13").optString("home"), STATION_NAME, "the renamed home");
            assertEquals(after.getJSONObject("globals").getJSONArray("timetable").getJSONObject(0).getString("loc"),
                STATION_NAME, "the renamed locomotive's timetable row");
        });
    }

    /** The Sync's refusal while a file of the setup "Main" is held. */
    private static String heldRefusal()
    {
        return I18n.f("sync.ui.setupNotWritten", I18n.f("autosetup.ui.setupNamed", I18n.f("ui.quoted", "Main")),
            I18n.t("autosetup.ui.fixHeldFiles"));
    }

    /** No setup built in the window, as before a user's first opening: a repair goes to the file. */
    private static void noSetupBuilt(TrainControlUI ui)
    {
        Components.onTheEventThread(() ->
        {
            Reflect.setRun(ui, "autonomySession", null);
            return null;
        });
    }

    /** The question that says what renames left unwritten. */
    private static Answering.Question said(List<Answering.Question> asked, String start)
    {
        return asked.stream().filter(q -> q.message != null && q.message.contains(start)).findFirst()
            .orElseThrow(() -> new AssertionError("nothing said the configuration kept the old name"));
    }

    /** These files held open, as another program would, until closed. */
    private static final class Holding implements AutoCloseable
    {
        private final List<java.io.RandomAccessFile> streams = new ArrayList<>();

        Holding(java.io.File[] files) throws java.io.IOException
        {
            for (java.io.File f : files) streams.add(new java.io.RandomAccessFile(f, "r"));
        }

        @Override
        public void close() throws java.io.IOException
        {
            for (java.io.RandomAccessFile s : streams) s.close();
        }
    }

    /**
     * Only a pressed Sync asks: the sync an edit owes, run as an editor closes, leaves a locomotive renamed at the
     * station as it is, adds no copy, opens no table, logs only that it held the station's locomotive back, and reads
     * the station's locomotives once, for itself (D171, FR-249).
     *
     * MUTATION: in `TrainControlUI.doSync`, ask on every sync (`pressedSync(c != null ? c : this, answered)`).
     */
    @Test(timeOut = 180000)
    public void testAnOwedSyncAsksNothingAboutRenames() throws Exception
    {
        final String old = "FR-220 owed";
        final String no = String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[1]);

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            if (rig.model.getLocByName(STATION_NAME) == null) rig.model.newMM2Locomotive(old, 10);
            else rig.model.renameLoc(STATION_NAME, old);

            rig.model.setNetworkCommState(true);

            int locos = rig.station.requests("/app/api/locos");
            rig.takeLog();

            try (Answering answering = Answering.start(m -> m != null && m.contains(old) ? Answering.press(no)
                : Answering.pressAt(0)); SyncTable table = SyncTable.answering(SyncTable.answer()))
            {
                owedSync(rig, ui);

                List<String> log = rig.takeLog();
                org.traincontrol.base.Locomotive here = rig.model.getLocByName(old);
                assertEquals(Collections.frequency(log, I18n.f("loc.renamePendingNotAdded", STATION_NAME, old,
                    here.getDecoderTypeLabel(), here.getAddress())), 1, "the owed sync did not log the hold-back once");
                assertEquals(renameLines(log, old, STATION_NAME), new ArrayList<String>(), "the owed sync logged the"
                    + " rename check");
                assertTrue(table.shown().isEmpty(), "the owed sync opened the table");
                assertNull(rig.model.getLocByName(STATION_NAME), "the owed sync added a copy");

                assertFalse(answering.asked().stream().anyMatch(m -> m.contains(old)), "the owed sync asked about the"
                    + " rename: " + answering.asked());
            }

            assertEquals(rig.station.requests("/app/api/locos") - locos, 1, "the owed sync read the station's"
                + " locomotives twice");

            assertNotNull(rig.model.getLocByName(old), "the owed sync renamed " + old);
        });
    }

    /**
     * A pressed Sync's row starts on Ask Again; Keep As Is keeps the name, adds no copy under the station's, and is
     * logged.  The same name is then not shown again, only logged as answered before, until the station gives the
     * locomotive another name, which is shown.
     *
     * MUTATION: in `RenameProposals.Row.asksName`, leave out `!isNameKept()`; or in `ManualSync.apply`, leave out the
     * `loc.renameKeptAsAnswered` line; in `MarklinControlStation.syncThroughTheNewParser`, leave out `!nameTurnedDown(l)`.
     */
    @Test(timeOut = 240000)
    public void testANoIsKeptUntilTheStationOffersAnotherName() throws Exception
    {
        final String old = "FR-220 kept";
        final String renamed = STATION_NAME + " B";
        final AtomicReference<String> stationName = new AtomicReference<>(STATION_NAME);

        inAWindow(renaming(stationName), (rig, ui) ->
        {
            assertEquals(keptOnce(rig, ui, old).startsOn.get(old), "ASK", "the row does not start on Ask Again");

            assertNotNull(rig.model.getLocByName(old), "Keep renamed " + old);
            assertNull(rig.model.getLocByName(STATION_NAME), "the sync added a copy under the name kept against");

            assertEquals(renameLines(rig, old, STATION_NAME), Collections.singletonList(I18n.f("loc.renameKept", old,
                STATION_NAME)), "the pressed sync did not log the Keep");

            assertEquals(answering(rig, ui, old, "KEEP").size(), 0, "a Keep was asked again for the same name");

            assertEquals(renameLines(rig, old, STATION_NAME), Collections.singletonList(I18n.f(
                "loc.renameKeptAsAnswered", old, STATION_NAME)), "the pressed sync did not log the Keep kept");

            stationName.set(renamed);

            List<SyncTable.Shown> again = answering(rig, ui, old, "KEEP");

            assertEquals(again.size(), 1, "the station's new name was not asked about");
            assertEquals(text(again.get(0), old, "RENAME"), I18n.f("sync.ui.rename", old, renamed),
                "the row is not about the new name");
        });
    }

    /**
     * A Keep outlasts a restart: saved with the locomotive, it is not asked again by the restarted program's Sync, which
     * logs it as answered before.
     *
     * MUTATION: in `MarklinControlStation.newLocomotive(MarklinSimpleComponent)`, leave out
     * `setDeclinedStationName`.
     */
    @Test(timeOut = 240000)
    public void testANoSurvivesARestart() throws Exception
    {
        final String old = "FR-220 restart";
        final java.io.File root = Files.createTempDirectory("tc-sync-restart").toFile();
        final BiFunction<String, Integer, byte[]> cs3 = StandInStation.cs3("260", INFO);

        inAWindow(root, cs3, (rig, ui) ->
        {
            keptOnce(rig, ui, old);

            assertNull(rig.model.saveState(false), "the saved data was not written");
        });

        inAWindow(root, cs3, (rig, ui) ->
        {
            assertNotNull(rig.model.getLocByName(old), "precondition: the restart did not read " + old);

            rig.takeLog();

            assertEquals(answering(rig, ui, old, "KEEP").size(), 0, "the restarted program asked the Keep again");

            assertEquals(renameLines(rig, old, STATION_NAME), Collections.singletonList(I18n.f(
                "loc.renameKeptAsAnswered", old, STATION_NAME)), "the restarted program did not log the No kept");
        });
    }

    /**
     * The fixture, with the locomotive list it is asked for while `holding` is set held back until `release`, and
     * `asked` counted down as it is.
     */
    private static BiFunction<String, Integer, byte[]> holdingTheRenameRead(CountDownLatch asked,
        CountDownLatch release, AtomicBoolean holding)
    {
        final BiFunction<String, Integer, byte[]> cs3 = StandInStation.cs3("260", INFO);

        return (path, n) ->
        {
            if ("/app/api/locos".equals(path) && holding.getAndSet(false))
            {
                asked.countDown();

                try
                {
                    release.await(60, TimeUnit.SECONDS);
                }
                catch (InterruptedException stop)
                {
                    Thread.currentThread().interrupt();
                }
            }

            return cs3.apply(path, n);
        };
    }

    /** The fixture, with the station's name for the locomotive at address 10 as `name` holds it now. */
    private static BiFunction<String, Integer, byte[]> renaming(AtomicReference<String> name)
    {
        return rewriting(list -> list.replace("\"" + STATION_NAME + "\"", "\"" + name.get() + "\""));
    }

    /** The fixture, with its locomotive list rewritten by `locos` each time it is asked for. */
    private static BiFunction<String, Integer, byte[]> rewriting(java.util.function.UnaryOperator<String> locos)
    {
        final BiFunction<String, Integer, byte[]> cs3 = StandInStation.cs3("260", INFO);

        return (path, n) ->
        {
            byte[] body = cs3.apply(path, n);

            return !"/app/api/locos".equals(path) || body == null ? body
                : locos.apply(new String(body, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
        };
    }

    /** Runs a sync owed by an edit, as `editorGone` runs it with no window to tell, to its end. */
    private static void owedSync(StationRig rig, TrainControlUI ui) throws Exception
    {
        int syncs = rig.station.requests("/config/geraet.vrs");

        ((AtomicBoolean) support.Reflect.field(TrainControlUI.class, "syncOwed").get(ui)).set(true);

        SwingUtilities.invokeLater(() -> ui.doSync(null));

        assertTrue(Settle.until(() -> rig.station.requests("/config/geraet.vrs") > syncs, 60000),
            "the owed sync never ran");
        assertTrue(syncEnded(ui), "the owed sync never ended");

        Components.settle();
    }

    /**
     * A rename answered in the table while the layout folder is gone, with no setup built and with one, rejects the
     * sync, naming the folder by its path once and saying it cannot be found, with OK alone as Retry cannot help; nothing
     * is renamed (OB-537).  A sync once the folder is back renames.
     *
     * MUTATION: in `SetupRepairs.repairOnDisk`, return false for every setup that does not exist; or in
     * `AutonomyLifecycle.unwritable`, leave out the folder that cannot be found; and this fails.
     */
    @Test(timeOut = 400000)
    public void testARenameWhileTheFolderIsGoneRejectsTheSync() throws Exception
    {
        final String old = "RV2 away old";

        inAWindow(Files.createTempDirectory("tc-sync-renames").toFile(), StandInStation.cs3("260", INFO),
            Scenario.folderFor("live-snapshot"), (rig, ui) ->
        {
            java.io.File layout = new java.io.File(ui.localLayoutPath());
            java.io.File away = new java.io.File(layout.getPath() + "-away");

            assertTrue(rig.model.syncWithCS2() >= 0, "precondition: the sync that imports the fixtures failed");

            for (boolean built : new boolean[] {false, true})
            {
                List<Boolean> unchanged = new java.util.concurrent.CopyOnWriteArrayList<>();
                renamedHere(rig, old);
                Components.onTheEventThread(() ->
                {
                    Reflect.setRun(ui, "autonomySession", null);
                    if (built) ui.getAutonomySession();
                    return null;
                });

                List<Answering.Question> asked;
                final String line = I18n.f("sync.ui.setupNotWritten", I18n.f("autosetup.ui.setupIn", layout.getPath()),
                    I18n.t("autosetup.ui.folderNotFound"));

                assertTrue(layout.renameTo(away), "precondition: the folder could not be taken away");
                try
                {
                    asked = pressSync(rig, ui, SyncTable.answer(old, "RENAME"), m ->
                    {
                        if (!m.contains(line)) return Answering.pressAt(0);
                        unchanged.add(rig.model.getLocByName(old) != null);
                        away.renameTo(layout);
                        return Answering.pressAt(0);
                    }, a -> a.asked().stream().anyMatch(m -> m.contains(line)));
                }
                finally
                {
                    if (away.isDirectory()) away.renameTo(layout);
                }

                assertEquals(unchanged, Arrays.asList(true), "not said once, nothing taken, with the setup built: "
                    + built);
                assertEquals(said(asked, line).buttons.size(), 1, "the refusal offers more than OK");
                assertEquals(said(asked, line).message.split(java.util.regex.Pattern.quote(layout.getPath()), -1).length,
                    2, "the refusal does not name the folder once: " + said(asked, line).message);
                assertNotNull(rig.model.getLocByName(old), "the refused sync renamed, with the setup built: " + built);
                asked = pressSync(rig, ui, SyncTable.answer(old, "RENAME"), m -> Answering.pressAt(0),
                    testTheSyncAsksAboutRenamedLocomotives::saidDone);
                assertNotNull(rig.model.getLocByName(STATION_NAME), "the sync once the folder was back did not"
                    + " rename " + old + ", with the setup built: " + built);
                assertTrue(said(asked, I18n.t("ui.infoSyncComplete")).message.contains(I18n.f("ui.infoSyncRenamed",
                    1)), "the summary does not say the rename, with the setup built: " + built);
            }
        });
    }

    /**
     * A layout folder that would not read at the start (D224), back before Retry, is read again then: a deletion and a
     * sync's rename are each made after one refusal naming the folder as unreadable, Retry kept, and the folder is held
     * no more (OB-537), nor named by the Autonomy menu (OB-558).  The station's page windows stay open through the read
     * that found the folder still away, and close once it reads, as at a layout switch, while the folder's remembered
     * ones open, as at a start (D269).
     *
     * MUTATION: in `AutonomyLifecycle.unwritable`, leave out reading the held folder again, or the held folder; in
     * `AutonomyLifecycle.setupTakesLocomotiveEdits`, give a held folder the held files' reason; in
     * `TrainControlUI.closeThePageWindowsOnceAHeldFolderReads`, leave out the call, the `!held`, or the
     * `restoreLayoutTitles()`; each fails.
     */
    @Test(timeOut = 400000)
    public void testAFolderHeldAtTheStartIsReadAgainAtRetry() throws Exception
    {
        final String old = "RV2 start held";

        for (boolean sync : new boolean[] {false, true})
        {
            List<String> said = new java.util.concurrent.CopyOnWriteArrayList<>();
            List<Integer> openAtTheRefusal = new java.util.concurrent.CopyOnWriteArrayList<>();
            TrainControlUI[] shown = new TrainControlUI[1];
            Boolean rememberWas = null;

            // The folder is put back at the first refusal; a second is canceled
            try (Answering answering = Answering.start(m ->
            {
                String folder = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");
                String line = I18n.f(sync ? "sync.ui.setupNotWritten" : "loc.ui.editSetupNotWritten", I18n.f(
                    "autosetup.ui.setupIn", folder), I18n.t("autosetup.ui.fixFolderHeld"));
                if (!m.contains(line)) return Answering.pressAt(0);
                said.add(m);
                if (said.size() > 1) return Answering.press(I18n.t("ui.cancel"));
                try
                {
                    // The folder was read once already, still away
                    openAtTheRefusal.add(pageWindows(shown[0]).size());
                    support.Trees.copyForTheRun(new java.io.File("test/test_layout"), new java.io.File(folder));
                }
                catch (Exception e)
                {
                    throw new IllegalStateException(e);
                }
                return Answering.press(I18n.t("loc.ui.renameSetupRetry"));
            });
                StationRig rig = heldAtTheStart())
            {
                TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

                try
                {
                    assertTrue(syncEnded(ui), "precondition: the start-up sync never ended");
                    assertNotNull(rig.model.getLayoutFolderHeld(), "precondition: the start held no folder");
                    assertEquals(autonomyBody(ui), java.util.Collections.singletonList(I18n.t("autosetup.ui.menuFolderHeld")
                        + " (gray)"), "precondition: the Autonomy menu, held, does not say so");
                    renamedHere(rig, old);
                    rig.model.setNetworkCommState(true);
                    shown[0] = ui;
                    openTwoPageWindows(ui);
                    List<?> stations = pageWindows(ui);
                    rememberWas = rememberTheFoldersPageWindows();

                    try (SyncTable table = SyncTable.answering(SyncTable.answer(old, "RENAME")))
                    {
                        SwingUtilities.invokeLater(sync ? () -> ui.doSync(ui) : () -> ui.locomotiveActions().deleteLoc(old, (java.awt.event.MouseEvent) null));
                        assertTrue(Components.waitFor(() -> rig.model.getLocByName(old) == null || said.size() > 1,
                            60000), "nothing was made: " + answering.asked());
                        AskingWindows.awaitAnswered();
                        assertTrue(syncEnded(ui), "a sync never ended");
                    }

                    assertEquals(said.size(), 1, "the folder was not said once, then read again, at a sync: " + sync);
                    assertNull(rig.model.getLocByName(old), "Retry made nothing, at a sync: " + sync);
                    assertNull(rig.model.getLayoutFolderHeld(), "the folder is still held, at a sync: " + sync);
                    assertFalse(autonomyBody(ui).toString().contains(I18n.t("autosetup.ui.menuFolderHeld")),
                        "the Autonomy menu still says the folder could not be read, at a sync: " + sync);
                    assertEquals(openAtTheRefusal, Arrays.asList(2), "the read with the folder away closed page windows,"
                        + " at a sync: " + sync);
                    assertTheFoldersPageWindowsAreBack(ui, stations, ", at a sync: " + sync);
                }
                finally
                {
                    if (rememberWas != null) forgetTheFoldersPageWindows(rememberWas);
                    SwingUtilities.invokeAndWait(ui::dispose);
                }
            }
        }
    }

    /**
     * With a run or an editor up, Save's rename while the folder held at the start reads again is refused as a sync is,
     * before the folder is read: nothing is reloaded under them, the folder stays held and the name stays (OB-537).
     *
     * MUTATION: in `AutonomyLifecycle.setupTakesLocomotiveEdits`, leave out the run or the editor gate, and this fails.
     */
    @Test(timeOut = 400000)
    public void testAHeldFolderIsNotReadAgainUnderARunOrAnEditor() throws Exception
    {
        final String old = "B4 held";
        for (boolean running : new boolean[] {true, false})
        {
            try (Answering answering = Answering.start(m -> Answering.pressAt(0)); StationRig rig = heldAtTheStart())
            {
                TrainControlUI ui = (TrainControlUI) rig.model.getGUI();
                org.traincontrol.automation.Layout railway = new org.traincontrol.automation.Layout(rig.model);
                try
                {
                    assertTrue(syncEnded(ui), "precondition: the start-up sync never ended");
                    assertNotNull(rig.model.getLayoutFolderHeld(), "precondition: the start held no folder");
                    // The folder would read now, so only the gates keep it held
                    support.Trees.copyForTheRun(new java.io.File("test/test_layout"), new java.io.File(
                        TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "")));
                    renamedHere(rig, old);
                    Locomotive loc = rig.model.getLocByName(old);
                    java.util.function.Supplier<List<?>> shown = () -> rig.model.getLayoutList().stream()
                        .map(rig.model::getLayout).collect(java.util.stream.Collectors.toList());
                    List<?> pages = shown.get();
                    int before = answering.asked().size();
                    if (running) Reflect.set(MarklinControlStation.class, rig.model, "autoLayout", railway);
                    railway.setStagingInProgress(running);
                    Reflect.set(TrainControlUI.class, ui, "editorOnItsWay", !running);
                    Object actions = ui.locomotiveActions();
                    java.lang.reflect.Method save = Reflect.method(actions.getClass(), "writeNameAndAddress",
                        java.awt.Component.class, Locomotive.class, String.class, String.class,
                        Locomotive.decoderType.class);
                    Object done = Components.onTheEventThread(() -> save.invoke(actions, ui, loc, old + " new", "",
                        loc.getDecoderType()));
                    assertEquals(done, Boolean.FALSE, "Save was not refused, running: " + running);
                    List<String> said = answering.asked();
                    assertEquals(said.subList(before, said.size()), Arrays.asList(I18n.t(running ? "autolayout.ui"
                        + ".errorCannotEditLocomotivesWhileRunning" : "loc.ui.errorEditorOpenNoLinkOrSync")),
                        "not the gate's refusal alone, running: " + running);
                    assertEquals(loc.getName(), old, "the rename was made, running: " + running);
                    assertNotNull(rig.model.getLayoutFolderHeld(), "the folder was read again, running: " + running);
                    assertEquals(shown.get(), pages, "the pages were reloaded, running: " + running);
                }
                finally
                {
                    railway.setStagingInProgress(false);
                    Reflect.set(MarklinControlStation.class, rig.model, "autoLayout", null);
                    Reflect.set(TrainControlUI.class, ui, "editorOnItsWay", false);
                    SwingUtilities.invokeAndWait(ui::dispose);
                }
            }
        }
    }

    /** A station rig whose layout folder, empty, is held from the start (D224). */
    private static StationRig heldAtTheStart() throws Exception
    {
        java.io.File root = Files.createTempDirectory("tc-sync-held").toFile();
        return new StationRig(root, StandInStation.cs3("260", INFO), true, true, new java.io.File(root, "none"));
    }

    /** Opens page windows on two of the station's pages, as the Layout tab does. */
    private static void openTwoPageWindows(TrainControlUI ui) throws Exception
    {
        java.lang.reflect.Method show = Reflect.method(TrainControlUI.class, "showLayoutPopup", String.class, int.class);
        Components.onTheEventThread(() -> show.invoke(ui, "Startpackung", 30) == show.invoke(ui, "Main Layout", 30));
        assertTrue(Components.waitFor(() -> pageWindows(ui).size() == 2, 20000), "precondition: the two page windows"
            + " did not open");
    }

    /** The page windows the window keeps, open ones only. */
    private static List<?> pageWindows(TrainControlUI ui)
    {
        try
        {
            return ((List<?>) Reflect.get(TrainControlUI.class, ui, "popups")).stream()
                .filter(w -> ((java.awt.Window) w).isVisible()).collect(java.util.stream.Collectors.toList());
        }
        catch (Exception e)
        {
            throw new IllegalStateException(e);
        }
    }

    /** The folder layout's pages whose windows stay remembered while the folder is held (FR-245), at size 30. */
    private static final List<String> REMEMBERED = Arrays.asList("1 - Main", "2 - Bottom");

    /** Where a remembered page window stood. */
    private static java.awt.Point placeOf(String page)
    {
        return new java.awt.Point(100 + 60 * REMEMBERED.indexOf(page), 120 + 60 * REMEMBERED.indexOf(page));
    }

    /** Remembers windows on the folder's REMEMBERED pages, each at its own place; returns Remember's setting before. */
    private static boolean rememberTheFoldersPageWindows()
    {
        java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();
        boolean was = prefs.getBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, true);
        prefs.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, true);
        prefs.put(Preference.PAGE_TITLES.key + "_30", String.join("<<delimiter>>", REMEMBERED));
        for (String page : REMEMBERED)
        {
            prefs.putInt("LayoutPopupUI_" + page + "_30_x", placeOf(page).x);
            prefs.putInt("LayoutPopupUI_" + page + "_30_y", placeOf(page).y);
        }
        return was;
    }

    private static void forgetTheFoldersPageWindows(boolean rememberWas)
    {
        java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();
        prefs.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, rememberWas);
        prefs.remove(Preference.PAGE_TITLES.key + "_30");
        for (String page : REMEMBERED)
        {
            for (String part : new String[] {"_x", "_y", "_width", "_height", "_state"})
            {
                prefs.remove("LayoutPopupUI_" + page + "_30" + part);
            }
        }
    }

    /** The station's windows are closed, the folder's remembered ones open at their places, and an exit saves them. */
    private static void assertTheFoldersPageWindowsAreBack(TrainControlUI ui, List<?> stations, String where)
        throws Exception
    {
        java.util.Set<String> remembered = new java.util.HashSet<>(REMEMBERED);
        java.util.function.Supplier<java.util.Set<String>> open = () -> pageWindows(ui).stream()
            .map(w -> ((org.traincontrol.gui.layout.LayoutPopupWindow) w).getLayoutTitle())
            .collect(java.util.stream.Collectors.toSet());
        assertTrue(Components.waitFor(() -> open.get().equals(remembered), 30000), "the folder's remembered page"
            + " windows did not replace the station's" + where + ": " + open.get());
        assertTrue(stations.stream().noneMatch(w -> ((java.awt.Window) w).isVisible()), "a station's page window"
            + " stayed open" + where);
        for (Object w : pageWindows(ui))
        {
            String page = ((org.traincontrol.gui.layout.LayoutPopupWindow) w).getLayoutTitle();
            assertEquals(((java.awt.Window) w).getLocation(), placeOf(page), "not at its remembered place" + where
                + ": " + page);
        }

        SwingUtilities.invokeAndWait(() -> Reflect.<String>call(TrainControlUI.class, ui, "saveState", false));
        assertEquals(new java.util.HashSet<>(Arrays.asList(TrainControlUI.getPrefs().get(
            Preference.PAGE_TITLES.key + "_30", "").split("<<delimiter>>"))), remembered, "the exit did not save"
            + " them" + where);
    }

    /**
     * A Sync with the folder held at the start back reads the folder (D224): the station's page windows close, as at
     * a layout switch, instead of showing whichever of the folder's pages shares a page ID, and the folder's remembered
     * ones open, as at a start (D269).
     *
     * MUTATION: in `TrainControlUI.closeThePageWindowsOnceAHeldFolderReads`, leave out the call, or the
     * `restoreLayoutTitles()`, or pass true; each fails.
     */
    @Test(timeOut = 240000)
    public void testASyncThatReadsTheHeldFolderClosesThePageWindows() throws Exception
    {
        try (Answering answering = Answering.start(m -> Answering.pressAt(0)); StationRig rig = heldAtTheStart())
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();
            Boolean rememberWas = null;
            try
            {
                assertTrue(syncEnded(ui), "precondition: the start-up sync never ended");
                String folder = rig.model.getLayoutFolderHeld();
                assertNotNull(folder, "precondition: the start held no folder");
                openTwoPageWindows(ui);
                List<?> stations = pageWindows(ui);
                rememberWas = rememberTheFoldersPageWindows();
                support.Trees.copyForTheRun(new java.io.File("test/test_layout"), new java.io.File(folder));
                rig.model.setNetworkCommState(true);
                SwingUtilities.invokeLater(() -> ui.doSync(ui));
                assertTrue(Components.waitFor(() -> saidDone(answering), 60000), "the sync did not end: "
                    + answering.asked());
                AskingWindows.awaitAnswered();
                assertTrue(syncEnded(ui), "a sync never ended");
                assertNull(rig.model.getLayoutFolderHeld(), "precondition: the sync did not read the folder");
                assertTheFoldersPageWindowsAreBack(ui, stations, "");
            }
            finally
            {
                if (rememberWas != null) forgetTheFoldersPageWindows(rememberWas);
                SwingUtilities.invokeAndWait(ui::dispose);
            }
        }
    }

    /** The station's locomotive at address 10 held here as `old`, as though renamed at the station since. */
    private static void renamedHere(StationRig rig, String old)
    {
        // The start-up sync may have read the station already: then its locomotive is the one renamed here
        if (rig.model.getLocByName(STATION_NAME) == null) rig.model.newMM2Locomotive(old, 10);
        else rig.model.renameLoc(STATION_NAME, old);

        rig.takeLog();
    }

    /**
     * Presses Sync answering `old`'s row `answer` and OK to the rest, until the sync says it is done; the tables that
     * had a row for it.
     */
    private static List<SyncTable.Shown> answering(StationRig rig, TrainControlUI ui, String old, String answer)
        throws Exception
    {
        pressSync(rig, ui, SyncTable.answer(old, answer), m -> Answering.pressAt(0),
            testTheSyncAsksAboutRenamedLocomotives::saidDone);
        return rowsFor(old);
    }

    /** `old` held here as renamed at the station, kept as it is in one table: that table. */
    private static SyncTable.Shown keptOnce(StationRig rig, TrainControlUI ui, String old) throws Exception
    {
        renamedHere(rig, old);
        List<SyncTable.Shown> asked = answering(rig, ui, old, "KEEP");
        assertEquals(asked.size(), 1, "precondition: the rename was not asked once");
        return asked.get(0);
    }

    /** `old` held here as renamed at the station, left on Ask Again in one table, with no copy added. */
    private static void leftToAsk(StationRig rig, TrainControlUI ui, String old) throws Exception
    {
        renamedHere(rig, old);
        assertEquals(answering(rig, ui, old, "ASK").size(), 1, "precondition: the rename was not asked");
        assertNull(rig.model.getLocByName(STATION_NAME), "Ask Again added a copy under the station's name");
    }

    /** What an answer's radio says to a screen reader, in a table shown. */
    private static String text(SyncTable.Shown s, String row, String answer) throws Exception
    {
        return Components.onTheEventThread(() -> s.in(row, answer, javax.swing.AbstractButton.class)
            .getAccessibleContext().getAccessibleName());
    }

    /** The tables the last pressSync showed that had a row for this locomotive. */
    private static List<SyncTable.Shown> rowsFor(String name)
    {
        List<SyncTable.Shown> with = new ArrayList<>();
        for (SyncTable.Shown s : tables) if (s.rows.contains(name)) with.add(s);
        return with;
    }

    /** The rename check's own lines about this offer, and its "nothing to rename", logged since the last take. */
    private static List<String> renameLines(StationRig rig, String old, String station)
    {
        return renameLines(rig.takeLog(), old, station);
    }

    /** The same, of these log lines. */
    private static List<String> renameLines(List<String> log, String old, String station)
    {
        List<String> lines = new ArrayList<>(log);

        lines.retainAll(Arrays.asList(I18n.f("loc.renameApplied", old, station), I18n.f("loc.renameKept", old, station),
            I18n.f("loc.renameKeptAsAnswered", old, station), I18n.f("loc.renameNotApplied", old, station),
            I18n.f("loc.renameClosed", old, station), I18n.t("loc.ui.infoNoLocomotivesToRename"),
            I18n.f("loc.syncLeftToAsk", old), I18n.f("loc.syncRowChanged", old)));

        return lines;
    }

    /** Nothing renamed, kept or copied under the station's name for this offer; its one log line is `key`. */
    private static void notRenamed(StationRig rig, String old, String station, String key)
    {
        assertNotNull(rig.model.getLocByName(old), old + " was renamed to " + station);
        assertNull(rig.model.getLocByName(old).getDeclinedStationName(), "the offer of " + station + " was kept");
        assertNull(rig.model.getLocByName(station), "the sync added a copy under " + station);
        assertEquals(renameLines(rig, old, station), Collections.singletonList(I18n.f(key, old, station)), "the offer"
            + " was not logged as " + key);
    }

    /** Whether the sync has said it is complete, with or without the table's account after. */
    private static boolean saidDone(Answering answering)
    {
        return answering.asked().stream().anyMatch(m -> m.startsWith(I18n.t("ui.infoSyncComplete"))
            || m.equals(I18n.t("ui.infoSyncNothingDiffers")));
    }

    /**
     * A delete the program refuses is not the user's No: while the locomotive holding the station's name is moving with
     * the power on, Apply's rename onto it is refused without a question, logged as not renamed and kept nowhere, and
     * once it stops the next Sync's Apply asks the delete question.
     *
     * MUTATION: in `ManualSync.renamed`, keep a Keep whenever the holder is still there (drop the
     * `answer == JOptionPane.NO_OPTION` test); or, in `LocomotiveActions.deleteLoc`, leave out the `answered` reset, and
     * an earlier No to another delete is kept.
     */
    @Test(timeOut = 240000)
    public void testARefusedDeleteIsNotANo() throws Exception
    {
        final String old = "FR-220 refused";
        final String onto = I18n.f("loc.ui.confirmRenameOntoLocomotive", old, STATION_NAME);

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            renamedHere(rig, old);

            // The station's name held by another locomotive, at another address, moving
            rig.model.newMM2Locomotive(STATION_NAME, 233);

            org.traincontrol.base.Locomotive holder = rig.model.getLocByName(STATION_NAME);

            // A No to another locomotive's delete first, which a refused delete must not inherit
            rig.model.newMM2Locomotive(old + " other", 234);

            try (Answering answering = Answering.start(m -> Answering.press(String.valueOf(
                WrappingOptionPaneUI.YES_NO_OPTS[1]))))
            {
                SwingUtilities.invokeLater(() -> ui.locomotiveActions().deleteLoc(old + " other", (java.awt.event.MouseEvent) null));

                assertTrue(answering.awaitAsked(1, 30000), "precondition: the delete question was not asked");

                AskingWindows.awaitAnswered();
            }

            support.SettingsWindow.power(ui, rig.model, true);
            holder.setSpeed(40);
            rig.takeLog();

            pressSync(rig, ui, SyncTable.answer(old, "RENAME"), m -> Answering.pressAt(0),
                testTheSyncAsksAboutRenamedLocomotives::saidDone);

            assertNull(rig.model.getLocByName(old).getDeclinedStationName(), "the refused delete was kept");
            assertEquals(renameLines(rig, old, STATION_NAME), Collections.singletonList(I18n.f("loc.renameNotApplied",
                old, STATION_NAME)), "the refused delete was not logged as not renamed");

            holder.setSpeed(0);

            List<Answering.Question> asked = pressSync(rig, ui, SyncTable.answer(old, "RENAME"), m -> m != null
                && m.contains(old) ? Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[1])) : Answering.pressAt(0),
                testTheSyncAsksAboutRenamedLocomotives::saidDone);

            assertTrue(asked.stream().anyMatch(q -> q.message.startsWith(onto)), "the delete question was not asked"
                + " once the locomotive had stopped");
        });
    }

    /**
     * A row left on Ask Again renames nothing and keeps nothing: it is logged as left to ask, the sync adds no copy
     * under the station's name, and the next Sync shows the row again.
     *
     * MUTATION: in `ManualSync.apply`, treat Ask Again as Keep; or in
     * `MarklinControlStation.syncThroughTheNewParser`, leave out `setHeldBackStationName`.
     */
    @Test(timeOut = 240000)
    public void testAClosedQuestionKeepsNothing() throws Exception
    {
        final String old = "FR-220 closed";

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            leftToAsk(rig, ui, old);

            assertNotNull(rig.model.getLocByName(old), "Ask Again renamed " + old);
            assertNull(rig.model.getLocByName(old).getDeclinedStationName(), "Ask Again was kept");
            assertEquals(renameLines(rig, old, STATION_NAME), Collections.singletonList(I18n.f("loc.syncLeftToAsk",
                old)), "Ask Again was not logged");
            assertEquals(answering(rig, ui, old, "ASK").size(), 1, "the next Sync did not ask again");
        });
    }

    /**
     * A rename left unanswered gets no copy under the station's name from any sync until it is answered: the sync an
     * edit owes next holds the station's locomotive back as a pending rename, and says so in the log (FR-249).
     *
     * MUTATION: in `MarklinControlStation.syncThroughTheNewParser`, leave out `setHeldBackStationName`, and this fails.
     */
    @Test(timeOut = 240000)
    public void testAskAgainAddsNoCopyUntilAnswered() throws Exception
    {
        final String old = "FR-220 closed, then owed";

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            leftToAsk(rig, ui, old);

            rig.takeLog();

            try (Answering answering = Answering.start(m -> Answering.pressAt(0)))
            {
                owedSync(rig, ui);
            }

            org.traincontrol.base.Locomotive here = rig.model.getLocByName(old);

            assertNull(rig.model.getLocByName(STATION_NAME), "the owed sync added a copy of the rename still unanswered");
            assertNotNull(here, "the owed sync renamed " + old);
            assertTrue(rig.takeLog().contains(I18n.f("loc.renamePendingNotAdded", STATION_NAME, old,
                here.getDecoderTypeLabel(), here.getAddress())), "the owed sync did not log the rename it held back");
        });
    }

    /**
     * A row whose locomotive is renamed away while the table is open is left, with a log line, and nothing is held back
     * but by rule: the sync an edit owes next still adds no copy of the other row's station locomotive, a rename still
     * pending (FR-249).
     *
     * MUTATION: in `ManualSync.apply`, leave out the `getLocByName(name) != r.loco` check, and the rename of the
     * locomotive gone throws; or in `MarklinControlStation.syncThroughTheNewParser`, leave out `setHeldBackStationName`.
     */
    @Test(timeOut = 240000)
    public void testQuestionsThatThrowPartwayHoldNothingBackAfter() throws Exception
    {
        final String first = "THR first";
        final String firstAtTheStation = "1047 005-2";
        final String gone = "THR gone";

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            renamedHere(rig, gone);

            // MM2 address 16, which the station lists before BR 10 001
            if (rig.model.getLocByName(firstAtTheStation) == null) rig.model.newMM2Locomotive(first, 16);
            else rig.model.renameLoc(firstAtTheStation, first);

            pressSync(rig, ui, SyncTable.answer(gone, "RENAME"), s -> rig.model.renameLoc(gone, gone + " away"),
                m -> Answering.pressAt(0), testTheSyncAsksAboutRenamedLocomotives::saidDone);

            assertEquals(rowsFor(first).size(), 1, "precondition: the first row was not shown");
            assertNull(rig.model.getLocByName(gone), "precondition: the second row's locomotive is still there");
            assertNull(rig.model.getLocByName(firstAtTheStation), "precondition: Ask Again added a copy");
            assertTrue(rig.takeLog().contains(I18n.f("loc.syncRowChanged", gone)), "the row whose locomotive changed"
                + " was not logged as left");
            assertNull(rig.model.getLocByName(STATION_NAME), "the row whose locomotive changed was renamed");

            try (Answering answering = Answering.start(m -> Answering.pressAt(0)))
            {
                owedSync(rig, ui);
            }

            assertNull(rig.model.getLocByName(firstAtTheStation), "the owed sync added a copy of the rename still"
                + " pending");
            assertNotNull(rig.model.getLocByName(first), "the owed sync renamed " + first);
        });
    }

    /**
     * A Central Station multi-unit still lists a member whose rename was answered Keep As Is: the station names the
     * member by the name kept against, which is the locomotive here that kept its own.
     *
     * MUTATION: in `MarklinLocomotive.getModelMultiUnitLocomotives`, look each member up by its name alone again.
     */
    @Test(timeOut = 240000)
    public void testAMultiUnitStillListsAMemberWhoseRenameWasAnsweredNo() throws Exception
    {
        final String head = "MF+ER";
        final String member = "MF 5028 DSB";
        final String old = "XFF member";

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            if (rig.model.getLocByName(head) == null)
            {
                try (Answering answering = Answering.start(m -> Answering.pressAt(0)))
                {
                    owedSync(rig, ui);
                }
            }

            assertNotNull(rig.model.getLocByName(member), "precondition: the station's member is not here");

            rig.model.renameLoc(member, old);

            assertEquals(answering(rig, ui, old, "KEEP").size(), 1, "precondition: the rename was not asked");
            assertNull(rig.model.getLocByName(member), "precondition: the sync added a copy under the name kept against");

            assertEquals(rig.model.getLocByName(head).getModelMultiUnitLocomotives(), Collections.singletonList(
                rig.model.getLocByName(old)), "the multi-unit does not list the member that kept its own name");
        });
    }

    /**
     * Closing the delete question Apply's rename onto a held name asks is logged as closed, and keeps nothing.
     *
     * MUTATION: in `ManualSync.renamed`, leave out the `loc.renameClosed` outcome of the delete question.
     */
    @Test(timeOut = 180000)
    public void testAClosedDeleteQuestionIsLoggedAsClosed() throws Exception
    {
        final String old = "FR-220 closed delete";

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            renamedHere(rig, old);

            if (rig.model.getLocByName(STATION_NAME) == null) rig.model.newMM2Locomotive(STATION_NAME, 10);

            rig.takeLog();

            pressSync(rig, ui, SyncTable.answer(old, "RENAME"), m -> m != null && m.contains(old) ? Answering.pressAt(99)
                : Answering.pressAt(0), testTheSyncAsksAboutRenamedLocomotives::saidDone);

            assertNull(rig.model.getLocByName(old).getDeclinedStationName(), "closing the delete question kept it");
            assertEquals(renameLines(rig, old, STATION_NAME), Collections.singletonList(I18n.f("loc.renameClosed", old,
                STATION_NAME)), "closing the delete question was not logged as closed");
        });
    }

    /**
     * A rename to a station name with a comma, which no route condition could hold, is grayed in its row with the
     * reason, so the row stays on Ask Again; the sync adds no copy under that name, and the next Sync offers it again.
     *
     * MUTATION: in `MarklinControlStation.differences`, leave out the `isNameUsable` reason; or in
     * `MarklinControlStation.syncThroughTheNewParser`, leave out `setHeldBackStationName`.
     */
    @Test(timeOut = 240000)
    public void testARenameRefusedAfterYesAddsNoCopy() throws Exception
    {
        final String old = "FR-220 unusable";
        final String unusable = "BR 10, 001";
        final AtomicReference<String> stationName = new AtomicReference<>(STATION_NAME);

        inAWindow(renaming(stationName), (rig, ui) ->
        {
            renamedHere(rig, old);
            stationName.set(unusable);

            assertEquals(answering(rig, ui, old, "RENAME").size(), 1, "precondition: the rename was not asked");
            javax.swing.AbstractButton apply = rowsFor(old).get(0).in(old, "RENAME", javax.swing.AbstractButton.class);
            assertFalse(Components.onTheEventThread(apply::isEnabled), "Apply was not grayed");
            assertEquals(Components.onTheEventThread(apply::getToolTipText),
                I18n.t("sync.ui.whyNameUnusable"), "the grayed Apply does not say why");

            notRenamed(rig, old, unusable, "loc.syncLeftToAsk");
        });
    }

    /**
     * A run that begins while the table is open stops Apply's rename: the refusal is said once, nothing is renamed,
     * kept or copied, and it is logged as not renamed.
     *
     * MUTATION: in `ManualSync.apply`, leave out `ui.refuseWhileAutonomyRunning(c)`.
     */
    @Test(timeOut = 240000)
    public void testARunBegunMeanwhileStopsTheRename() throws Exception
    {
        final String old = "FR-220 run";

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            renamedHere(rig, old);

            org.traincontrol.automation.Layout railway = new org.traincontrol.automation.Layout(rig.model);
            List<Answering.Question> asked;

            try
            {
                // The run begins while the table is open
                asked = pressSync(rig, ui, SyncTable.answer(old, "RENAME"), s ->
                {
                    try
                    {
                        support.Reflect.set(MarklinControlStation.class, rig.model, "autoLayout", railway);
                    }
                    catch (ReflectiveOperationException e)
                    {
                        throw new IllegalStateException(e);
                    }
                    railway.setStagingInProgress(true);
                }, m -> Answering.pressAt(0), testTheSyncAsksAboutRenamedLocomotives::saidDone);
            }
            finally
            {
                railway.setStagingInProgress(false);
                support.Reflect.set(MarklinControlStation.class, rig.model, "autoLayout", null);
            }

            assertEquals(rowsFor(old).size(), 1, "precondition: the rename was not in the table");
            assertEquals(asked.stream().filter(q -> I18n.t("autolayout.ui.errorCannotEditLocomotivesWhileRunning")
                .equals(q.message)).count(), 1L, "the run's refusal was not said once");

            notRenamed(rig, old, STATION_NAME, "loc.renameNotApplied");
        });
    }

    /**
     * Apply to a new name forgets the Keep for the old one and is logged as renamed: when the station later gives the
     * locomotive the name kept against before, that is asked about again.
     *
     * MUTATION: in `ManualSync.renamed`, leave out `l.setDeclinedStationName(null)` after the rename, or return
     * `loc.renameNotApplied` in place of `loc.renameApplied`.
     */
    @Test(timeOut = 240000)
    public void testAYesForgetsTheNo() throws Exception
    {
        final AtomicReference<String> stationName = new AtomicReference<>(STATION_NAME);
        final String old = "FR-220 yes";
        final String renamed = STATION_NAME + " B";

        inAWindow(renaming(stationName), (rig, ui) ->
        {
            keptOnce(rig, ui, old);

            rig.takeLog();
            stationName.set(renamed);

            answering(rig, ui, old, "RENAME");

            assertNotNull(rig.model.getLocByName(renamed), "Apply did not rename " + old + " to " + renamed);
            assertEquals(renameLines(rig, old, renamed), Collections.singletonList(I18n.f("loc.renameApplied", old,
                renamed)), "the rename was not logged as renamed");

            stationName.set(STATION_NAME);

            assertEquals(answering(rig, ui, renamed, "KEEP").size(), 1, "the name kept against before was not asked"
                + " about again after Apply");
        });
    }

    /**
     * A Keep is forgotten once the station no longer offers the name: the station giving the locomotive its name here
     * logs "No locomotives to rename", and when it then offers the name kept against again, that is asked again.
     *
     * MUTATION: in `ManualSync.apply`, keep the Keep of a locomotive the station no longer offers a name for (leave
     * out its `setDeclinedStationName(null)`), or in `askAndApply` leave out the "nothing to rename" line.
     */
    @Test(timeOut = 240000)
    public void testANoIsForgottenWhenTheStationStopsOffering() throws Exception
    {
        final String old = "FR-220 forgotten";
        final AtomicReference<String> stationName = new AtomicReference<>(STATION_NAME);
        final BiFunction<String, Integer, byte[]> renamingIt = renaming(stationName);

        // The station's list cut to its locomotive at address 10, so no other offer or refusal is logged
        inAWindow((path, n) ->
        {
            byte[] body = renamingIt.apply(path, n);

            if (!"/app/api/locos".equals(path) || body == null) return body;

            org.json.JSONArray all = new org.json.JSONArray(new String(body, StandardCharsets.UTF_8));
            org.json.JSONArray one = new org.json.JSONArray();

            for (int i = 0; i < all.length(); i++)
            {
                if ("0xa".equals(all.getJSONObject(i).optString("uid"))) one.put(all.get(i));
            }

            return one.toString().getBytes(StandardCharsets.UTF_8);
        }, (rig, ui) ->
        {
            keptOnce(rig, ui, old);

            rig.takeLog();
            stationName.set(old);

            assertEquals(answering(rig, ui, old, "KEEP").size(), 0, "a name the station has was asked about");
            assertEquals(renameLines(rig, old, STATION_NAME), Collections.singletonList(I18n.t(
                "loc.ui.infoNoLocomotivesToRename")), "nothing to rename was not logged");

            stationName.set(STATION_NAME);

            assertEquals(answering(rig, ui, old, "KEEP").size(), 1, "the Keep was kept after the station stopped"
                + " offering the name");
        });
    }

    /**
     * A pressed Sync shows a locomotive held here at another address than the station's in one row, on Ask Again, whose
     * Apply says the change, and Apply gives it the station's address (FR-246).
     *
     * MUTATION: in `MarklinControlStation.differences`, put nothing in `addressedAt`, and nothing is asked.
     */
    @Test(timeOut = 180000)
    public void testAPressedSyncAsksAboutAnotherAddressAndUsesItWhenTold() throws Exception
    {
        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            movedHere(rig);

            SyncTable.Shown shown = pressedOnce(rig, ui, "ADDRESS");
            assertEquals(shown.startsOn.get(STATION_NAME), "ASK", "the row does not start on Ask Again");
            assertEquals(text(shown, STATION_NAME, "ADDRESS"), I18n.f("sync.ui.changeAddress", STATION_NAME, 10));

            assertEquals(rig.model.getLocByName(STATION_NAME).getAddress(), 10, "Apply did not give it the station's"
                + " address");
            assertEquals(rig.model.getLocList().stream().filter(STATION_NAME::equals).count(), 1L,
                "the sync added a copy under the station's name");
        });
    }

    /**
     * Keep leaves the address and is not asked again, across a restart, until the station's address for the
     * locomotive changes, which is asked about (FR-246).
     *
     * MUTATION: in `ManualSync.apply`, leave out Keep's `setDeclinedStationAddress`, or in
     * `MarklinControlStation.newLocomotive(MarklinSimpleComponent)` leave out `setDeclinedStationAddress`.
     */
    @Test(timeOut = 300000)
    public void testAKeptAddressIsNotAskedAgainUntilTheStationsAddressChanges() throws Exception
    {
        final java.io.File root = Files.createTempDirectory("tc-sync-address").toFile();
        final AtomicInteger at = new AtomicInteger(10);
        final BiFunction<String, Integer, byte[]> cs3 = addressing(at);
        final String keep = "KEEP";

        inAWindow(root, cs3, (rig, ui) ->
        {
            movedHere(rig);

            assertEquals(pressing(rig, ui, keep).size(), 1, "precondition: the address was not asked about");
            assertEquals(rig.model.getLocByName(STATION_NAME).getAddress(), 70, "Keep gave it the station's address");
            assertTrue(rig.takeLog().contains(I18n.f("loc.addressKept", STATION_NAME, 10, 70)), "the sync did not log"
                + " the address kept");

            assertNull(rig.model.saveState(false), "the saved data was not written");
        });

        inAWindow(root, cs3, (rig, ui) ->
        {
            assertEquals(pressing(rig, ui, keep).size(), 0, "a kept address was asked again");

            at.set(12);

            assertEquals(text(pressedOnce(rig, ui, keep), STATION_NAME, "ADDRESS"), I18n.f("sync.ui.changeAddress",
                STATION_NAME, 12));
            assertEquals(rig.model.getLocByName(STATION_NAME).getAddress(), 70, "Keep gave it the station's address");
        });
    }

    /**
     * A locomotive held here at 10 that the station has at 3, while it calls the one at 10 another name, is one row
     * with no answer, and the Sync changes nothing about it, every time; renamed here by hand to the station's name at
     * 10, the next Sync asks nothing and adds the station's locomotive at 3 (FR-249).
     *
     * MUTATION: in the `RenameProposals.Row` constructor, set `byHand` false, and the row offers the rename.
     */
    @Test(timeOut = 360000)
    public void testARenamedAndReAddressedLocomotiveIsOneQuestion() throws Exception
    {
        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            renamedAndMovedHere(rig);

            for (String answer : new String[] {"RENAME", "ADDRESS"})
            {
                SyncTable.Shown s = pressedOnce(rig, ui, answer);
                assertEquals(Arrays.asList(s.in(AT_3, "RENAME", javax.swing.AbstractButton.class), s.in(AT_3, "ADDRESS",
                    javax.swing.AbstractButton.class)), Arrays.asList(null, null), "the row offers a change");
                assertEquals(rig.model.getLocByName(AT_3).getAddress(), 10, "the Sync moved it");
                assertNull(rig.model.getLocByName(STATION_NAME), "the Sync renamed it or added a copy");
            }

            rig.model.renameLoc(AT_3, STATION_NAME);

            assertEquals(pressing(rig, ui, "KEEP").size(), 0, "asked again once fixed by hand");
            assertEquals(rig.model.getLocByName(AT_3).getAddress(), 3, "the station's locomotive at 3 was not added");
        });
    }

    /**
     * A sync nobody pressed changes no address: the owed sync of an edit and the model's own sync, as at start-up or
     * a reconnect, leave a locomotive held here at another address as it is, and log it (FR-246).
     *
     * MUTATION: in `MarklinControlStation.adoptCentralStationAddress`, leave out the `takesStationAddress` check.
     */
    @Test(timeOut = 180000)
    public void testASyncNobodyPressedChangesNoAddress() throws Exception
    {
        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            movedHere(rig);
            owedSync(rig, ui);

            assertEquals(rig.model.getLocByName(STATION_NAME).getAddress(), 70, "the owed sync of an edit gave it the"
                + " station's address");
            assertTrue(rig.takeLog().contains(I18n.f("loc.addressDiffersAtStation", STATION_NAME, 10, 70)),
                "the owed sync did not log the station's other address");

            assertTrue(rig.model.syncWithCS2() >= 0, "precondition: the model's own sync failed");
            assertEquals(rig.model.getLocByName(STATION_NAME).getAddress(), 70, "the model's own sync gave it the"
                + " station's address");
        });
    }

    /**
     * Locomotive Settings' Sync shows its own locomotive's row alone, over that window, and Apply renames it; another
     * locomotive's address difference is left as an automatic sync leaves it (FR-249).
     *
     * MUTATION: in `SyncDifferencesWindow.ask`, leave out the `only` test, and the table shows both rows.
     */
    @Test(timeOut = 180000)
    public void testLocomotiveSettingsSyncShowsItsOwnRowAndApplyRenamesIt() throws Exception
    {
        final String old = "BR 10 here";

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            renamedHere(rig, old);
            rig.model.changeLocAddress(AT_3, 4, MarklinLocomotive.decoderType.MM2);

            SyncTable.Shown shown = settingsSync(rig, ui, old, SyncTable.answer(old, "RENAME", AT_3, "ADDRESS"));

            assertEquals(shown.heading, I18n.t("sync.ui.headingOne"));
            assertTrue(shown.dialog.getOwner() instanceof org.traincontrol.gui.locomotive.LocomotiveSettingsWindow,
                "not asked over Locomotive Settings");
            assertEquals(rig.model.getLocByName(AT_3).getAddress(), 4, "the other locomotive took the station's address");
            assertTrue(rig.model.getLocByName(old) == null && rig.model.getLocByName(STATION_NAME) != null,
                "Apply did not rename it to the station's name");
        });
    }

    /**
     * Locomotive Settings' Sync of a locomotive the station has at another address: Keep As Is records the decline,
     * and Apply gives it the station's address for this sync alone (FR-249).
     *
     * MUTATION: in `ManualSync.apply`, leave out `setDeclinedStationAddress(r.stationAddress)` under KEEP.
     */
    @Test(timeOut = 240000)
    public void testLocomotiveSettingsSyncAsksAboutItsAddress() throws Exception
    {
        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            movedHere(rig);
            final org.traincontrol.base.Locomotive loc = rig.model.getLocByName(STATION_NAME);

            settingsSync(rig, ui, STATION_NAME, SyncTable.answer(STATION_NAME, "KEEP"));
            assertEquals(loc.getDeclinedStationAddress(), Integer.valueOf(10), "Keep As Is was not recorded");
            assertEquals(loc.getAddress(), 70, "Keep As Is changed its address");

            // Asked again once the Keep is forgotten
            loc.setDeclinedStationAddress(null);
            settingsSync(rig, ui, STATION_NAME, SyncTable.answer(STATION_NAME, "ADDRESS"));
            assertEquals(loc.getAddress(), 10, "Apply did not give it the station's address");
            assertFalse(loc.takesStationAddress(10), "the answer outlived its sync");
        });
    }

    /**
     * Locomotive Settings' Sync of an ignored locomotive shows its row on Ignore, and Ask Again un-ignores it without
     * renaming it or adding the station's copy (FR-249).
     *
     * MUTATION: in `ManualSync.apply`, leave out `r.loco.setSyncIgnored(false)`, and it stays ignored.
     */
    @Test(timeOut = 180000)
    public void testLocomotiveSettingsSyncOfAnIgnoredLocomotiveCanUnIgnoreIt() throws Exception
    {
        final String old = "BR 10 ignored";

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            renamedHere(rig, old);
            final org.traincontrol.base.Locomotive loc = rig.model.getLocByName(old);
            loc.setSyncIgnored(true);

            SyncTable.Shown shown = settingsSync(rig, ui, old, SyncTable.answer(old, "ASK"));

            assertEquals(shown.startsOn.get(old), "IGNORE", "its row does not start on Ignore");
            assertFalse(loc.isSyncIgnored(), "Ask Again left it ignored");
            assertSame(rig.model.getLocByName(old), loc, "Ask Again renamed it");
            assertNull(rig.model.getLocByName(STATION_NAME), "the sync added a copy under the station's name");
        });
    }

    /**
     * Locomotive Settings' Sync of a locomotive that matches the station asks nothing, leaves another locomotive's
     * rename to the next manual Sync (no rename, no copy), and says the sync is done (FR-249).
     *
     * MUTATION: in `TrainControlUI.syncLocomotiveFrom`, leave out the `saySynced` call, and nothing is said.
     */
    @Test(timeOut = 180000)
    public void testLocomotiveSettingsSyncOfAMatchingLocomotiveAsksNothing() throws Exception
    {
        final String old = "BR 10 elsewhere";

        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            renamedHere(rig, old);

            settingsSync(rig, ui, AT_3, null);
            assertNotNull(rig.model.getLocByName(old), "the other locomotive was renamed");
            assertNull(rig.model.getLocByName(STATION_NAME), "the sync added a copy under the station's name");
        });
    }

    /**
     * Locomotive Settings' Sync of a locomotive the table leaves to fix by hand shows its gray row alone and changes
     * nothing (FR-249).
     *
     * MUTATION: in `SyncDifferencesWindow.ask`, leave out `|| r.byHand`, and no table is shown; or in
     * `ManualSync.apply`, count `r.byHand` alone, and the other locomotive's row is counted too.
     */
    @Test(timeOut = 180000)
    public void testLocomotiveSettingsSyncOfALocomotiveFixedByHandShowsItsGrayRow() throws Exception
    {
        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            renamedAndMovedHere(rig);
            // The station's two names swapped here: another locomotive left to fix by hand
            rig.model.newMM2Locomotive(STATION_NAME, 3);

            SyncTable.Shown shown = settingsSync(rig, ui, AT_3, SyncTable.answer());

            assertNotNull(shown.in(AT_3, "byHand", javax.swing.JLabel.class), "its row is not the gray one");
            assertEquals(rig.model.getLocByName(AT_3).getAddress(), 10, "the Sync moved it");
            assertEquals(rig.model.getLocByName(STATION_NAME).getAddress(), 3, "the Sync moved the other locomotive");
            assertEquals(closing, I18n.t("ui.infoSyncComplete") + "\n\n" + I18n.f("ui.infoSyncByHand", 1),
                "the closing message counts the locomotive alone, not the other one to fix by hand");
        });
    }

    /**
     * Locomotive Settings' Sync reads the station off the event thread: while the station holds back its locomotive
     * list (up to 5 s), the program still answers, and the table still comes (FR-249).
     *
     * MUTATION: in `TrainControlUI.syncLocomotiveFrom`, call `pressedSync` inside the `invokeLater`, and the event
     * thread waits out the station.
     */
    @Test(timeOut = 180000)
    public void testLocomotiveSettingsSyncLeavesTheProgramAnsweringWhileTheStationIsSlow() throws Exception
    {
        final AtomicBoolean slow = new AtomicBoolean(false);
        final CountDownLatch listing = new CountDownLatch(1), measured = new CountDownLatch(1);
        final BiFunction<String, Integer, byte[]> station = StandInStation.cs3("260", INFO);

        inAWindow((path, n) ->
        {
            if (slow.get() && path.startsWith("/app/api/lo"))
            {
                listing.countDown();

                try
                {
                    measured.await(5, TimeUnit.SECONDS);
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
            }

            return station.apply(path, n);
        }, (rig, ui) ->
        {
            movedHere(rig);
            rig.model.setNetworkCommState(true);

            final org.traincontrol.base.Locomotive loc = rig.model.getLocByName(STATION_NAME);
            final CountDownLatch synced = new CountDownLatch(1);
            long blocked;

            assertTrue(SettingsWindow.open(ui, loc, org.traincontrol.gui.locomotive.LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null),
                "precondition: Locomotive Settings did not open");

            try (Answering answering = Answering.start(m -> Answering.pressAt(0));
                SyncTable table = SyncTable.answering(SyncTable.answer()))
            {
                slow.set(true);
                SwingUtilities.invokeLater(() -> ui.syncLocomotiveFrom(loc, SettingsWindow.showing(), synced::countDown));
                assertTrue(listing.await(30, TimeUnit.SECONDS), "precondition: the station was not asked for its list");

                long start = System.nanoTime();
                SwingUtilities.invokeAndWait(() -> { });
                blocked = (System.nanoTime() - start) / 1000000;
                measured.countDown();

                assertTrue(synced.await(90, TimeUnit.SECONDS), "the sync never ended");
                assertTrue(Components.waitFor(() -> saidDone(answering), 60000), "the sync did not say it was done");
                AskingWindows.awaitAnswered();

                assertEquals(table.shown().size(), 1, "not asked in one table");
                assertEquals(table.shown().get(0).rows, Collections.singletonList(STATION_NAME));
            }
            finally
            {
                slow.set(false);
                measured.countDown();
                SettingsWindow.closeIfOpen();
            }

            assertTrue(blocked < 1500, "the event thread waited " + blocked + " ms for the station");
        });
    }

    /**
     * Presses Sync in Locomotive Settings of `name` with a station connected, answers its one table, which must hold
     * that row alone, as `table` says (null: no table may show), and OK to the rest until the sync says it is done.
     */
    private static SyncTable.Shown settingsSync(StationRig rig, TrainControlUI ui, String name,
        java.util.Map<String, String> table) throws Exception
    {
        final CountDownLatch synced = new CountDownLatch(1);
        final org.traincontrol.base.Locomotive loc = rig.model.getLocByName(name);

        rig.model.setNetworkCommState(true);
        assertTrue(SettingsWindow.open(ui, loc, org.traincontrol.gui.locomotive.LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null),
            "precondition: Locomotive Settings did not open");

        try (Answering answering = Answering.start(m -> Answering.pressAt(0));
            SyncTable answers = SyncTable.answering(table == null ? SyncTable.answer() : table))
        {
            SwingUtilities.invokeLater(() -> ui.syncLocomotiveFrom(loc, SettingsWindow.showing(), synced::countDown));

            assertTrue(synced.await(60, TimeUnit.SECONDS), "the sync never ended");
            List<SyncTable.Shown> shown = answers.shown();
            assertEquals(shown.size(), table == null ? 0 : 1, "tables shown");
            if (table != null) assertEquals(shown.get(0).rows, Collections.singletonList(name), "not its own row alone");
            assertTrue(Components.waitFor(() -> saidDone(answering), 60000), "the sync did not say it was done: "
                + answering.asked());
            AskingWindows.awaitAnswered();
            closing = answering.asked().stream().filter(m -> m.startsWith(I18n.t("ui.infoSyncComplete"))).findFirst()
                .orElse(null);

            return table == null ? null : shown.get(0);
        }
        finally
        {
            SettingsWindow.closeIfOpen();
        }
    }

    /** BR 10 001 held here at address 70, the station's at 10, as though its address was changed here since. */
    private static void movedHere(StationRig rig) throws Exception
    {
        if (rig.model.getLocByName(STATION_NAME) == null) rig.model.newMM2Locomotive(STATION_NAME, 70);
        else rig.model.changeLocAddress(STATION_NAME, 70, MarklinLocomotive.decoderType.MM2);

        rig.takeLog();
    }

    /** {@link #AT_3} held here at 10 and no BR 10 001 here, as though renamed and re-addressed at the station since. */
    private static void renamedAndMovedHere(StationRig rig) throws Exception
    {
        if (rig.model.getLocByName(STATION_NAME) != null) rig.model.deleteLoc(STATION_NAME);

        if (rig.model.getLocByName(AT_3) == null) rig.model.newMM2Locomotive(AT_3, 10);
        else rig.model.changeLocAddress(AT_3, 10, MarklinLocomotive.decoderType.MM2);

        rig.takeLog();
    }

    /** The fixture, with BR 10 001 at the station at the address `address` holds now. */
    private static BiFunction<String, Integer, byte[]> addressing(AtomicInteger address)
    {
        return rewriting(list ->
        {
            org.json.JSONArray all = new org.json.JSONArray(list);

            for (int i = 0; i < all.length(); i++)
            {
                org.json.JSONObject l = all.getJSONObject(i);

                // An MM2 locomotive's uid is its address
                if (STATION_NAME.equals(l.optString("name")))
                {
                    l.put("address", address.get()).put("uid", "0x" + Integer.toHexString(address.get()));
                }
            }

            return all.toString();
        });
    }

    /** As `pressing`, where exactly one table must have shown them. */
    private static SyncTable.Shown pressedOnce(StationRig rig, TrainControlUI ui, String answer) throws Exception
    {
        List<SyncTable.Shown> shown = pressing(rig, ui, answer);
        assertEquals(shown.size(), 1, "not asked in one table");
        return shown.get(0);
    }

    /** Presses Sync answering the rows of the locomotives of these claims so, OK to the rest; the tables with them. */
    private static List<SyncTable.Shown> pressing(StationRig rig, TrainControlUI ui, String answer) throws Exception
    {
        pressSync(rig, ui, SyncTable.answer(STATION_NAME, answer, AT_3, answer), m -> Answering.pressAt(0),
            testTheSyncAsksAboutRenamedLocomotives::saidDone);
        List<SyncTable.Shown> with = rowsFor(STATION_NAME);
        with.addAll(rowsFor(AT_3));
        return with;
    }

    private interface Claim
    {
        void run(StationRig rig, TrainControlUI ui) throws Exception;
    }

    /**
     * A locomotive cut off its key and then renamed by Apply can still be pasted, under its new name (OB-710).
     *
     * MUTATION: in `LocomotiveActions.refreshAfterEdit`, forget what is copied, as `forgetDeletedLocomotive` does.
     */
    @Test(timeOut = 240000)
    public void testARenameFromTheTableKeepsTheLocomotiveCut() throws Exception
    {
        inAWindow(StandInStation.cs3("260", INFO), (rig, ui) ->
        {
            JButton key = onAKey(ui, heldHere(rig));

            OwnClipboard.take();

            try
            {
                SwingUtilities.invokeAndWait(() -> ui.setCopyTarget(key, true));

                assertFalse(ui.buttonHasLocomotive(key), "precondition: the key was not cut");

                appliedRename(rig, ui);
                SwingUtilities.invokeAndWait(() -> ui.doPaste(key, false, false));

                assertNotNull(ui.getButtonLocomotive(key), "the cut locomotive was forgotten when it was renamed");
                assertEquals(ui.getButtonLocomotive(key).getName(), STATION_NAME, "the locomotive pasted");
            }
            finally
            {
                OwnClipboard.giveBack();
            }
        });
    }

    /**
     * Apply's rename on a loaded railway reaches the track diagram, the autonomy locomotive list and the layout's own
     * watchers: the station the locomotive stands at names it by the new name, its card in the list names it, and the
     * layout told what watches it that something changed.
     *
     * MUTATION: in `ManualSync.renamed`, leave out `ui.updateVisiblePoints()`, `ui.repaintAutoLocList(false)` or
     * `model.getAutoLayout().refreshUI()`; each fails its own assertion.
     */
    @Test(timeOut = 300000)
    public void testARenameFromTheTableReachesTheDiagramAndTheAutonomyList() throws Exception
    {
        onTheRailway((rig, ui) ->
        {
            Locomotive train = heldHere(rig);
            TileKey station = new TileKey("1 - Junction", 7, 3);

            SwingUtilities.invokeAndWait(() ->
            {
                ui.getAutonomySession().captions().setCaption(station, station);
                ui.getAutonomySession().trains().placeLocomotive(station, train.getName());
                rig.model.getAutoLayout().moveLocomotive(train.getName(),
                    ui.getAutonomySession().stations().facingsFor(station).keySet().iterator().next(), false);
                ui.showLayoutTab();
                ui.autonomySetupChanged();
                ui.rebuildRunningLayoutFromSetup();
            });
            Components.settle();

            assertTrue(Settle.until(() -> captionAt(ui, station).contains(BEFORE) && cardOf(ui, train) != null
                && BEFORE.equals(cardName(ui, train)), 15000), "precondition: the station says " + captionAt(ui, station)
                + " and the list has " + cardName(ui, train));

            AtomicInteger told = new AtomicInteger();

            rig.model.getAutoLayout().setCallback("probe", (edges, loc, locked) ->
            {
                told.incrementAndGet();

                return null;
            });

            // The station's own locomotive list is read, not the folder's; then the railway's folder is put back, as a
            // Sync on the station's layout reads the station's pages in place of the railway's (OB-595)
            String railway = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");
            StationRig.layoutFolder("");
            ((org.traincontrol.marklin.file.CS2File) Reflect.get(MarklinControlStation.class, rig.model, "fileParser"))
                .setDefaultLayoutDataLoc();
            rig.model.syncWithCS2();
            StationRig.layoutFolder(railway);

            appliedRename(rig, ui);

            assertTrue(told.get() > 0, "the layout's watchers were not told of the rename");
            assertTrue(Settle.until(() -> captionAt(ui, station).contains(STATION_NAME), 15000),
                "the station still says " + captionAt(ui, station) + " after the rename");
            assertTrue(Settle.until(() -> STATION_NAME.equals(cardName(ui, train)), 15000),
                "the autonomy list still names the locomotive " + cardName(ui, train));
        });
    }

    private static final String BEFORE = "SR old";

    /** BEFORE at address 10, held here; the station's own locomotive there, if the start-up sync read it, renamed. */
    private static Locomotive heldHere(StationRig rig)
    {
        if (rig.model.getLocByName(STATION_NAME) == null) rig.model.newMM2Locomotive(BEFORE, 10);
        else rig.model.renameLoc(STATION_NAME, BEFORE);

        return rig.model.getLocByName(BEFORE);
    }

    /** A press of Sync whose table answers Apply to BEFORE's rename, to its end. */
    private static void appliedRename(StationRig rig, TrainControlUI ui) throws Exception
    {
        pressSync(rig, ui, SyncTable.answer(BEFORE, "RENAME"), m -> Answering.pressAt(0),
            testTheSyncAsksAboutRenamedLocomotives::saidDone);

        assertNotNull(rig.model.getLocByName(STATION_NAME), "precondition: Apply did not rename " + BEFORE);
        Components.settle();
    }

    /** Puts the locomotive on the first key of the first page and gives the key. */
    @SuppressWarnings("unchecked")
    private static JButton onAKey(TrainControlUI ui, Locomotive loc) throws Exception
    {
        JButton key = ((java.util.Map<JButton, ?>) Reflect.get(TrainControlUI.class, ui, "labelMapping")).keySet()
            .iterator().next();

        ((List<java.util.HashMap<JButton, Locomotive>>) Reflect.get(TrainControlUI.class, ui, "locMapping")).get(0)
            .put(key, loc);

        return key;
    }

    private static String captionAt(TrainControlUI ui, TileKey station)
    {
        return Components.onTheEventThread(() ->
        {
            StringBuilder out = new StringBuilder();

            for (JLabel label : ui.getLayoutStations(station)) out.append(label.getText()).append('|');

            return out.toString();
        });
    }

    private static org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus cardOf(TrainControlUI ui, Locomotive train)
    {
        return Components.onTheEventThread(() ->
        {
            for (org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus card : Components.all(ui.getContentPane(),
                org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus.class, c -> true))
            {
                if (card.getLocomotive() == train) return card;
            }

            return null;
        });
    }

    private static String cardName(TrainControlUI ui, Locomotive train)
    {
        org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus card = cardOf(ui, train);

        return card == null ? "(no card)" : Components.onTheEventThread(() ->
        {
            try
            {
                return ((JLabel) Reflect.get(org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus.class, card, "locName"))
                    .getText();
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });
    }

    /** The claim in the real window over the single-switch railway, against the stand-in answering as a CS3 does. */
    private static void onTheRailway(Claim claim) throws Exception
    {
        inAWindow(Files.createTempDirectory("tc-sync-renames").toFile(), StandInStation.cs3("260", INFO),
            Scenario.folderFor("single-switch"), claim);
    }

    /** The claim in the real window against a stand-in answering so, once the window's start-up sync has ended. */
    private static void inAWindow(BiFunction<String, Integer, byte[]> answer, Claim claim) throws Exception
    {
        inAWindow(Files.createTempDirectory("tc-sync-renames").toFile(), answer, claim);
    }

    /** The same over this folder's saved data, so a second window over it is a restart. */
    private static void inAWindow(java.io.File root, BiFunction<String, Integer, byte[]> answer, Claim claim)
        throws Exception
    {
        inAWindow(root, answer, null, claim);
    }

    /** The same over a copy of the layout folder `railway`, which the window reads its autonomy railway from. */
    private static void inAWindow(java.io.File root, BiFunction<String, Integer, byte[]> answer, java.io.File railway,
        Claim claim) throws Exception
    {
        try (StationRig rig = new StationRig(root, answer, true, false, railway))
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

            try
            {
                assertTrue(syncEnded(ui), "precondition: the window's start-up sync never ended");

                claim.run(rig, ui);
            }
            finally
            {
                SwingUtilities.invokeAndWait(ui::dispose);
            }
        }
    }

    /** What the last settingsSync said when it was done. */
    private static String closing;

    /** The tables the last pressSync showed. */
    private static List<SyncTable.Shown> tables = new ArrayList<>();

    private static List<Answering.Question> pressSync(StationRig rig, TrainControlUI ui, java.util.Map<String, String> table,
        java.util.function.Function<String, Answering.Answer> rule,
        java.util.function.Predicate<Answering> seen) throws Exception
    {
        return pressSync(rig, ui, table, null, rule, seen);
    }

    /**
     * Presses Sync with a station connected (the table opens only then), answers the table as `table` says after
     * `look`, and the questions by `rule` until `seen` holds, then waits for every sync to end and gives back what was
     * asked, the questions counted after the wait; the tables shown go in `tables`.
     */
    private static List<Answering.Question> pressSync(StationRig rig, TrainControlUI ui, java.util.Map<String, String> table,
        java.util.function.Consumer<SyncTable.Shown> look, java.util.function.Function<String, Answering.Answer> rule,
        java.util.function.Predicate<Answering> seen) throws Exception
    {
        rig.model.setNetworkCommState(true);

        try (Answering answering = Answering.start(rule); SyncTable answers = SyncTable.answering(table, look))
        {
            SwingUtilities.invokeLater(() -> ui.doSync(ui));

            assertTrue(Components.waitFor(() -> seen.test(answering), 60000), "the sync did not ask about the rename: "
                + answering.asked());

            AskingWindows.awaitAnswered();

            assertTrue(syncEnded(ui), "a sync never ended");

            Components.settle();

            assertTrue(Settle.until(() -> seen.test(answering), 1000), "what was asked is gone");

            tables = answers.shown();
            return new ArrayList<>(answering.questions());
        }
    }
}
