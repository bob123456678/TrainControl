package ui;

import java.awt.Window;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.prefs.Preferences;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.LogPanel;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.MainWindow;
import support.ProgramConstants;
import support.Questions;
import support.Reflect;
import support.Settle;
import support.StandInStation;
import support.StationRig;
import support.SyncTable;
import support.Trees;

/**
 * The sync says in plain words when part of what the Central Station sent could not be read and was left as it was
 * (FR-169): the dialog the Sync menu raises, and the notice a start-up raises.  The sync is made through the real window
 * against a stand-in CS3, and the questions the program asks are read as the user would see them.
 *
 * MUTATION: have ManualSync.saySynced always pass `partial` false, and the sync with an unreadable route list
 * says everything matches; drop the `view.showSyncPartial()` call of MarklinControlStation.init, and the start-up says
 * nothing; show a partial read as information in ManualSync.saySynced, and it is not a warning.
 *
 * @author Adam
 */
public class testTheSyncSaysWhenPartOfTheDataWasNotRead
{
    private static final String ROUTES = "/app/api/automatics", DEVICE = "/config/geraet.vrs";

    /** What a station's web server answers for a list it cannot give: nothing is read of it, and what is held is left. */
    private static final byte[] A_WEB_PAGE = "<html>not json</html>".getBytes(StandardCharsets.UTF_8);

    /** The first line of the failed-Sync popup. */
    private static final String FAILED = I18n.f("ui.syncFailedRetry", "").split("\n")[0];

    private static final Preferences PREFS = TrainControlUI.getPrefs();

    @Test
    public void testTheDialogAndTheStartUpNoticeSayPartWasLeftAsItWas() throws Exception
    {
        onAWindow((rig, ui) ->
        {
            // One answerer for the whole claim: a dialog just answered is still showing for a moment, and a new answerer
            // would count it again
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                importTheFixtures(rig);
                ui.doSync(ui);
                assertTrue(answering.awaitAsked(1, 60000), "a sync that read everything asked nothing");

                rig.station.instead.put(ROUTES, A_WEB_PAGE);
                ui.doSync(ui);
                assertTrue(answering.awaitAsked(2, 60000), "the sync that read part asked nothing");
                rig.station.instead.clear();

                ui.showSyncPartial();
                assertTrue(answering.awaitAsked(3, 60000), "the start-up notice asked nothing");

                assertSaysAllMatches(answering.questions().get(0));
                assertEquals(answering.questions().get(0).title, I18n.t("sync.ui.title"), "the message's title");
                assertSaysPartWasLeft(answering.questions().get(1));

                String partial = answering.asked().get(1);
                String notice = answering.asked().get(2);

                assertTrue(partial.contains("could not be read") && partial.contains("log"),
                    "it says part was not read: " + partial);
                assertFalse(partial.contains(I18n.t("ui.infoSyncNothingDiffers")), "and never that all matches: " + partial);
                assertEquals(notice, I18n.t("ui.startupSyncPartial"));
                assertTrue(notice.contains("could not be read") && notice.contains("sync again"), "start-up says so: "
                    + notice);
            }
        });
    }

    /**
     * A start whose layout folder will not read, with the station answering, keeps the folder: the preference still
     * names it, the station's layout stands in as the layout in use for the session, the start says so once by the
     * folder's name, the exit keeps the folder's page windows remembered, and the next start reads the folder once it
     * is back (FR-245).
     *
     * MUTATION: in `MarklinControlStation.syncLayoutsFromConfiguredSource`, empty the preference again at a start; or
     * leave out the `view.showLayoutFolderHeld` call of `MarklinControlStation.init`; or `!layoutFolderHeld()` in
     * `TrainControlUI.saveLayoutTitles`; each fails its own assertion.
     */
    @Test(timeOut = 240000)
    public void testAStartWhoseLayoutFolderWillNotReadKeepsItAndSaysSo() throws Exception
    {
        final boolean rememberWas = PREFS.getBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, true);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            onAFolderThatWillNotRead(true, (rig, ui, folder) ->
            {
                String said = I18n.f("layout.ui.warnFolderUnreadAtStart", folder);

                assertFalse(folder.isEmpty(), "the start let the layout folder go");
                assertTrue(Components.waitFor(() -> answering.asked().contains(said), 30000), "the start did not say"
                    + " the folder could not be read: " + answering.asked());
                Components.settle();
                assertEquals(answering.asked().stream().filter(said::equals).count(), 1L, "not said once");
                assertEquals(answering.questions().get(answering.asked().indexOf(said)).type,
                    JOptionPane.WARNING_MESSAGE, "not as a warning");
                assertTrue(rig.model.getLayoutList().contains("Startpackung") && ui.isRemoteLayout(),
                    "the station's layout does not stand in: " + rig.model.getLayoutList());

                // The exit
                final String titles = Preference.PAGE_TITLES.key + "_"
                    + MainWindow.<Map<String, Integer>>part(ui, "layoutSizes").values().iterator().next();

                PREFS.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, true);
                PREFS.put(titles, "1 - Main");

                try
                {
                    Components.run(() -> MainWindow.call(ui, "saveState", false));
                    assertEquals(PREFS.get(titles, null), "1 - Main", "the exit forgot the folder's page windows");
                    assertEquals(folderInUse(), folder, "the exit let the folder go");
                }
                finally
                {
                    PREFS.remove(titles);
                }

                // The next start, the folder back
                Trees.copyForTheRun(new File("test/test_layout"), new File(folder));
                rig.model.clearLayouts();
                assertTrue(rig.model.syncWithCS2() >= 0, "the next start's sync failed");
                assertTrue(rig.model.getLayoutList().contains("1 - Main") && !ui.isRemoteLayout(), "the folder back,"
                    + " the next start did not read it: " + rig.model.getLayoutList());
            });
        }
        finally
        {
            PREFS.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, rememberWas);
        }
    }

    /**
     * While a start holds an unreadable layout folder, Switch to Central Station Layout is offered and lets the folder
     * go, as for any local folder: the preference is emptied and nothing is held, so the next start says nothing
     * (FR-245).  The Autonomy menu, its body and Start's refusal say the folder could not be read while it is held,
     * with no Download or Create (OB-558), and ask for a local copy after.
     *
     * MUTATION: in `TrainControlUI.repaintPathLabel`, keep the switch gray while the folder is held; or leave out the
     * `layoutFolderHeld = null` of `MarklinControlStation.syncLayoutsFromConfiguredSource`; or the held line of
     * `TrainControlUI.whyAutonomyIsUnavailable`; or the held test of `AutonomyMenu.buildItems` or of
     * `TrainControlUI.whyAutonomyWillNotStart`; or key either on the station's layout alone; or log
     * another text where the folder is held; or give the held item a tooltip; each fails.
     */
    @Test(timeOut = 240000)
    public void testSwitchToTheStationsLayoutLetsAHeldFolderGo() throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            onAFolderThatWillNotRead(true, (rig, ui, folder) ->
            {
                assertEquals(rig.model.getLayoutFolderHeld(), folder, "precondition: the start held no folder");

                String log = Components.onTheEventThread(MainWindow.<LogPanel>part(ui, "logView")::text);

                assertTrue(log.contains(I18n.f("layout.ui.warnFolderUnreadAtStart", folder)),
                    "the log does not say which folder was not read (OB-700): " + log);

                String held = I18n.f("autosetup.ui.tooltipFolderHeld", folder);

                assertTrue(autonomyTipIs(ui, held), "the Autonomy menu, the folder held, does not say the folder could"
                    + " not be read: " + ui.whyAutonomyIsUnavailable());
                assertEquals(Components.onTheEventThread(() -> MainWindow.<JTabbedPane>part(ui, "KeyboardTab")
                    .getToolTipTextAt(2)), TooltipText.wrappedIfLong(held), "the gray Auto tab, held (D537)");
                assertEquals(MainWindow.autonomyBody(ui),
                    Collections.singletonList(I18n.t("autosetup.ui.menuFolderHeld")
                    + " (gray)"), "the Autonomy menu, the folder held, offers a second copy of the layout or a tooltip"
                    + " the bar's already gives (OB-558)");
                assertEquals(Components.onTheEventThread(ui::whyAutonomyStartIsRefused), held, "Start, held");
                assertEquals(Components.onTheEventThread(() -> MainWindow.<String>call(ui, "whyAutonomyWillNotStart")), held,
                    "Start's tip, held");

                JMenuItem door = StationRig.switchItem(ui);

                ui.repaintPathLabel();
                Components.settle();
                assertEquals(Components.onTheEventThread(door::getToolTipText), I18n.t(
                    "ui.main.toolbar.tooltip.centralStationNotConnected"), "gray in a simulation, it says the wrong why");

                // A station on the wire, which the stand-in is and a simulation is not
                rig.connectAsAUser();
                ui.repaintPathLabel();
                Components.settle();
                assertTrue(Components.onTheEventThread(door::isEnabled), "the switch is gray while the folder is"
                    + " held: " + door.getToolTipText());

                Components.run(door::doClick);
                assertTrue(Settle.until(() -> folderInUse().isEmpty(), 30000), "the switch kept the folder");
                assertTrue(Settle.syncEnded(ui), "the switch's sync did not end; log " + logTail(rig));
                assertTrue(Settle.until(() -> rig.model.getLayoutList().contains("Startpackung"), 30000),
                    "the station's layout is not shown: " + rig.model.getLayoutList());
                assertNull(rig.model.getLayoutFolderHeld(), "the folder is still held, so the next start says so again");
                assertTrue(ui.isRemoteLayout(), "the station's layout is not the one in use");
                assertTrue(autonomyTipIs(ui, I18n.t("autosetup.ui.tooltipNeedsLocalLayout")), "the Autonomy menu, on"
                    + " the station's layout with nothing held, does not ask for a local copy: "
                    + ui.whyAutonomyIsUnavailable());
                assertEquals(MainWindow.autonomyBody(ui).get(0), I18n.t("autosetup.ui.menuNoSetupPossible"), "the Autonomy menu,"
                    + " the folder let go, does not offer a layout again");
                assertEquals(Components.onTheEventThread(ui::whyAutonomyStartIsRefused),
                    I18n.t("autosetup.ui.menuNoSetupPossible"), "Start, the folder let go");
            });
        }
    }

    /**
     * A start with no station whose layout folder will not read keeps the folder: nobody there takes the default No,
     * and the question, as the start asks it, names the folder and starts on No, which keeps it too (FR-245).
     *
     * MUTATION: in `TrainControlUI.createAndApplyEmptyLayout`, take Yes unattended (`proceed = true`), or ask the old
     * question starting on Yes; each fails its assertion.
     */
    @Test(timeOut = 240000)
    public void testAStartWithNoStationNamesTheUnreadFolderAndKeepsIt() throws Exception
    {
        final String demo = (String) ProgramConstants.get(TrainControlUI.class, "DEMO_LAYOUT_OUTPUT_PATH");
        final String[] no = {null};

        try (Answering answering = Answering.start(message -> Answering.pressAt(message.equals(no[0]) ? 1 : 0)))
        {
            onAFolderThatWillNotRead(false, (rig, ui, folder) ->
            {
                Components.settle();
                assertFalse(folder.isEmpty(), "precondition: no layout folder set");
                assertEquals(folderInUse(), folder, "the start let the folder go for a demo layout; said "
                    + answering.asked());

                // Somebody there is asked, and answers No
                no[0] = I18n.f("layout.ui.confirmDemoLayoutFolderUnread", folder, new File(demo).getAbsolutePath());

                int before = answering.asked().size();

                try
                {
                    MainWindow.call(ui, "setUnattended", false);
                    SwingUtilities.invokeLater(() -> ui.createAndApplyEmptyLayout(demo, true));
                    assertTrue(answering.awaitAsked(before + 1, 30000), "nothing was asked");
                    assertEquals(answering.asked().get(before), no[0], "the question does not name the folder");
                    assertEquals(answering.questions().get(before).startsOn, Questions.NO,
                        "the question does not start on No");
                    Components.settle();
                    assertEquals(folderInUse(), folder, "No let the folder go");
                }
                finally
                {
                    MainWindow.call(ui, "setUnattended", true);
                }
            });
        }
    }

    /**
     * With the window always on top, a failed Sync's message is on top too, as every other message is, so no window of
     * ours that follows Always on Top can cover it (OB-544).
     *
     * MUTATION: in `TrainControlUI.choseFirst`, set the dialog's always-on-top to `onTop` again, and it is not on top.
     */
    @Test(timeOut = 180000)
    public void testSyncFailedIsOnTopOverAWindowOnTop() throws Exception
    {
        onAWindow((rig, ui) ->
        {
            final String title = I18n.t("ui.syncFailedTitle");
            final long[] offSince = {0};

            // The raise tries twice, 400 ms each: off for longer than one try, it is over
            assertTrue(Settle.until(() ->
            {
                if (Components.onTheEventThread(ui::isAlwaysOnTop)) offSince[0] = 0;
                else if (offSince[0] == 0) offSince[0] = System.currentTimeMillis();

                return offSince[0] != 0 && System.currentTimeMillis() - offSince[0] > 600;
            }, 10000), "precondition: the start-up raise kept the window on top");

            Components.run(() -> ui.setAlwaysOnTop(true));
            rig.model.setNetworkCommState(true);
            rig.station.dropping = DEVICE;

            try (Answering answering = Answering.start(m -> Answering.pressAt(1));
                SyncTable table = SyncTable.answering(SyncTable.answer()))
            {
                SwingUtilities.invokeLater(() -> ui.doSync(ui));
                assertTrue(Components.waitFor(() -> answering.questions().stream().anyMatch(q ->
                    title.equals(q.title)), 60000), "the sync did not fail: " + answering.asked());
                Questions.awaitAnswered();
                assertTrue(Settle.syncEnded(ui), "a sync never ended");
                assertTrue(answering.questions().stream().filter(q -> title.equals(q.title)).findFirst().get()
                    .alwaysOnTop, "Sync failed is not on top over a window on top");
            }
            finally
            {
                Components.run(() -> ui.setAlwaysOnTop(false));
            }
        });
    }

    /**
     * A Sync that fails says why on the main window and offers Retry, which syncs again at once, and Close, which does
     * not.
     *
     * MUTATION: have TrainControlUI.doSync show "ui.errorSyncFailedSeeLog" alone on a failure, and no Retry is offered.
     */
    @Test
    public void testAFailedSyncSaysWhyAndRetries() throws Exception
    {
        onAWindow((rig, ui) ->
        {
            importTheFixtures(rig);

            // Retry for the first failure, with the station well again; Close for the second; OK for the rest
            AtomicInteger failures = new AtomicInteger();

            try (Answering answering = Answering.start(message ->
            {
                if (!message.startsWith(FAILED)) return Answering.pressAt(0);
                if (failures.incrementAndGet() > 1) return Answering.pressAt(1);

                rig.station.dropping = null;

                return Answering.pressAt(0);
            }))
            {
                rig.station.dropping = ROUTES;
                ui.doSync(ui);
                assertTrue(answering.awaitAsked(2, 60000), "the failure and the retry's result: " + answering.asked());

                Answering.Question failure = answering.questions().get(0);

                assertTrue(failure.message.startsWith(FAILED), "the failure says so: " + failure.message);
                assertTrue(failure.message.length() > I18n.f("ui.syncFailedRetry", "").length(), "and why: "
                    + failure.message);
                assertEquals(failure.buttons, Arrays.asList(I18n.t("ui.syncFailedRetryButton"),
                    I18n.t("ui.syncFailedCloseButton")));
                assertEquals(failure.title, I18n.t("ui.syncFailedTitle"));
                assertSame(failure.owner, ui, "on the main window");
                assertEquals(answering.asked().get(1), I18n.t("ui.infoSyncNothingDiffers"),
                    "Retry synced again, and the station answered");

                // Close: no further sync
                rig.station.dropping = ROUTES;
                ui.doSync(ui);
                assertTrue(answering.awaitAsked(3, 60000), "the second failure was not shown");
                assertTrue(answering.asked().get(2).startsWith(FAILED), answering.asked().get(2));

                int routesAsked = rig.station.requests(ROUTES);

                assertTrue(Settle.syncEnded(ui), "the sync did not end; log " + logTail(rig));
                assertFalse(answering.awaitAsked(4, 3000), "Close asked again: " + answering.asked());
                assertEquals(rig.station.requests(ROUTES), routesAsked, "Close synced again");
            }
        });
    }

    /**
     * A locomotive's own Sync (Locomotive Settings) says on that window what the main Sync says: that all matches, or,
     * over a station whose route list cannot be read, that part was left as it was.
     *
     * MUTATION: leave out the `saySynced` call of `TrainControlUI.syncLocomotiveFrom`, and it says nothing.
     */
    @Test
    public void testALocomotiveSyncSaysWhenPartWasNotRead() throws Exception
    {
        onAWindow((rig, ui) ->
        {
            importTheFixtures(rig);

            MarklinLocomotive loc = rig.model.newDCCLocomotive("PS train", 1931);

            ApplicationLook.installLookAndFeel();

            JFrame window = new JFrame();

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                // Waited for by `after`: the sync starts only once a worker has read the station
                CountDownLatch first = new CountDownLatch(1);
                CountDownLatch second = new CountDownLatch(1);

                ui.syncLocomotiveFrom(loc, window, first::countDown);
                assertTrue(first.await(60, TimeUnit.SECONDS), "the first sync did not end; log " + logTail(rig));
                assertTrue(answering.awaitAsked(1, 60000), "a sync that read everything said nothing");
                assertSaysAllMatches(answering.questions().get(0));

                rig.station.instead.put(ROUTES, A_WEB_PAGE);
                ui.syncLocomotiveFrom(loc, window, second::countDown);
                assertTrue(second.await(60, TimeUnit.SECONDS), "the second sync did not end; log " + logTail(rig));
                assertTrue(answering.awaitAsked(2, 60000), "a sync that read part said nothing on the window; log "
                    + logTail(rig));
                assertSaysPartWasLeft(answering.questions().get(1));
                assertSame(answering.questions().get(1).owner, window, "not on the window that asked");
            }
            finally
            {
                Components.run(window::dispose);
            }
        });
    }

    /**
     * A Sync pressed in the locomotive selector that fails says so on the selector, the window that asked, not on the
     * main window behind it.
     *
     * MUTATION: have TrainControlUI.choseFirst hang the popup off the main window again, and it is the failure's owner.
     */
    @Test
    public void testASyncThatFailsFromTheSelectorSaysSoOnTheSelector() throws Exception
    {
        onAWindow((rig, ui) ->
        {
            Window selector = MainWindow.part(ui, "selector");
            JButton sync = (JButton) Reflect.get(selector.getClass(), selector, "SyncWithCS");

            // Close for the failure; OK for anything else
            try (Answering answering = Answering.start(message -> Answering.pressAt(message.startsWith(FAILED) ? 1 : 0)))
            {
                rig.station.dropping = ROUTES;
                Components.run(sync::doClick);
                assertTrue(answering.awaitAsked(1, 60000), "the failure was not shown");

                Answering.Question failure = answering.questions().get(0);

                assertTrue(failure.message.startsWith(FAILED), "the failure says so: " + failure.message);
                assertSame(failure.owner, selector, "on the selector, whose Sync was pressed");
            }
        });
    }

    /**
     * The start-up's own sync, made by the application's init against a station whose routes cannot be read, raises the
     * notice.
     */
    @Test
    public void testTheStartUpSaysSoToo() throws Exception
    {
        StandInStation station = new StandInStation(cs3());

        station.instead.put(ROUTES, A_WEB_PAGE);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            new StationRig(aFolder(), station, true, true, null).onItsWindow((rig, ui) ->
            {
                assertTrue(answering.awaitAsked(1, 60000), "start-up asked nothing");
                assertEquals(answering.asked().get(0), I18n.t("ui.startupSyncPartial"));
            });
        }
    }

    /**
     * The failed-Sync popup gives one plain sentence for what went wrong, never the raw exception, a URL or a byte count.
     *
     * MUTATION: put `failure.getClass().getSimpleName() + ": " + failure.getMessage()` back in
     * `MarklinControlStation.describe`, and the popup names an exception.
     */
    @Test
    public void testAFailedSyncSaysWhatWentWrongInOnePlainSentence() throws Exception
    {
        onAWindow((rig, ui) ->
        {
            importTheFixtures(rig);

            try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
            {
                rig.station.dropping = ROUTES;
                ui.doSync(ui);
                assertTrue(answering.awaitAsked(1, 60000), "the failure was not shown");
                assertEquals(answering.asked().get(0), I18n.f("ui.syncFailedRetry", I18n.t("sync.failedInterrupted")),
                    "a connection dropped part way says so in plain words");
            }
        });
    }

    /**
     * "Switch to the Central Station's layout" with no layout folder open and the device file failing once, after the
     * type was learned, keeps the station's diagram and offers the same Retry popup as Sync.
     *
     * MUTATION: withhold the diagram whenever detection failed, whatever was learned before (drop `typeLearned` from
     * `MarklinControlStation.requireTheTypeKnown`), and the Layout tab is empty; drop the `say.run()` of
     * `TrainControlUI.fetchTheStationsPages` for no folder, and the popup is not shown.
     */
    @Test
    public void testTheSwitchToTheStationsLayoutKeepsTheDiagramAndOffersRetry() throws Exception
    {
        onAWindow((rig, ui) ->
        {
            // Not the folder the start-up made, which a failed switch brings back (OB-624)
            StationRig.layoutFolder("");
            rig.model.clearLayouts();
            importTheFixtures(rig);
            assertFalse(rig.model.getLayoutList().isEmpty(), "precondition: the station's diagram is loaded");

            try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
            {
                rig.station.dropping = DEVICE;
                StationRig.clickTheSwitch(ui);
                assertTrue(answering.awaitAsked(1, 60000), "the failure was not shown");
                rig.station.dropping = null;
                assertTrue(answering.asked().get(0).startsWith(FAILED), answering.asked().get(0));
                assertFalse(rig.model.getLayoutList().isEmpty(), "the station's diagram is gone though its type was known");
            }
        });
    }

    /**
     * Retry after a failed "Switch to the Central Station's layout" that read no pages, once the station answers, fills
     * the page box with the station's pages; the failure is the only thing said, with no "no layout" message stacked on
     * it.
     *
     * MUTATION: have the Retry of `TrainControlUI.fetchTheStationsPages` run `doSync(this)`, and the window stays
     * on the folder it started on.
     */
    @Test
    public void testRetryAfterAFailedSwitchToTheStationsLayoutListsThePages() throws Exception
    {
        onAWindow((rig, ui) ->
        {
            // Retry once the station answers again
            try (Answering answering = Answering.start(message ->
            {
                if (message.startsWith(FAILED)) rig.station.dropping = null;

                return Answering.pressAt(0);
            }))
            {
                rig.station.dropping = "/";
                StationRig.clickTheSwitch(ui);
                assertTrue(answering.awaitAsked(1, 60000), "the failure was not shown");
                assertTrue(answering.asked().get(0).startsWith(FAILED), answering.asked().get(0));

                // Not the pages of the folder the window started on, which are back until Retry is pressed (OB-624)
                assertTrue(Settle.until(() -> Components.onTheEventThread(() -> ui.isRemoteLayout()
                    && !rig.model.getLayoutList().isEmpty()), 60000), "Retry read no pages");
                Settle.until(() -> StationRig.pagesListed(ui).size() == rig.model.getLayoutList().size(), 20000);
                assertEquals(StationRig.pagesListed(ui).size(), rig.model.getLayoutList().size(),
                    "the page box lists other pages; said " + answering.asked());
                assertTrue(Settle.syncEnded(ui), "Retry's sync did not end; log " + logTail(rig));
                assertFalse(answering.awaitAsked(2, 3000), "more than the failure was said: " + answering.asked());
            }
        });
    }

    private static BiFunction<String, Integer, byte[]> cs3()
    {
        return StandInStation.cs3("260", "{\"softwareVersion\":\"2.6.1 (Build 3)\"}");
    }

    private static File aFolder() throws Exception
    {
        return Files.createTempDirectory("tc-sync-says").toFile();
    }

    /** Runs `claim` on the window of a stand-in CS3, its start-up over. */
    private static void onAWindow(StationRig.OnTheWindow claim) throws Exception
    {
        new StationRig(aFolder(), cs3(), true).onItsWindow((rig, ui) ->
        {
            awaitTheRaiseOver(ui);
            claim.run(rig, ui);
        });
    }

    private interface OnAnUnreadFolder
    {
        void run(StationRig rig, TrainControlUI ui, String folder) throws Exception;
    }

    /**
     * Runs `claim` on a window started on an empty layout folder, whose index cannot be read, its start-up over; the
     * station answers the start-up too where `station`.  The claim gets the folder as the start left it.
     */
    private static void onAFolderThatWillNotRead(boolean station, OnAnUnreadFolder claim) throws Exception
    {
        final File root = aFolder();
        final StationRig started = new StationRig(root, cs3(), true, station, new File(root, "none"));
        final String folder = folderInUse();

        started.onItsWindow((rig, ui) ->
        {
            awaitTheRaiseOver(ui);
            claim.run(rig, ui, folder);
        });
    }

    /** Waits until the start-up raise has handed Always on Top back: a question asked meanwhile stands under the window. */
    private static void awaitTheRaiseOver(TrainControlUI ui)
    {
        assertTrue(Settle.until(() -> !Components.onTheEventThread(ui::isAlwaysOnTop), 3000),
            "precondition: the start-up raise kept the window on top");
    }

    private static void importTheFixtures(StationRig rig)
    {
        assertTrue(rig.model.syncWithCS2() >= 0, "the sync that imports the fixtures failed");
    }

    private static void assertSaysAllMatches(Answering.Question said)
    {
        assertEquals(said.message, I18n.t("ui.infoSyncNothingDiffers"), "a sync that read everything says so");
        assertEquals(said.type, JOptionPane.INFORMATION_MESSAGE, "all read, not information");
    }

    private static void assertSaysPartWasLeft(Answering.Question said)
    {
        assertEquals(said.message, I18n.t("ui.infoSyncComplete") + "\n\n" + I18n.t("ui.infoSyncPartial"));
        assertEquals(said.type, JOptionPane.WARNING_MESSAGE, "part read, not a warning");
    }

    /** The layout folder in use, "" for the station's own. */
    private static String folderInUse()
    {
        return PREFS.get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");
    }

    /** Whether the Autonomy menu in the bar, brought up to date, shows the text as its tooltip. */
    private static boolean autonomyTipIs(TrainControlUI ui, String text)
    {
        Components.run(ui::refreshAutonomyAnchor);

        return TooltipText.wrapped(text).equals(Components.onTheEventThread(
            MainWindow.menu(ui, "autosetup.ui.menuAutonomy")::getToolTipText));
    }

    /** The last lines the model logged, for a failure's message. */
    private static String logTail(StationRig rig)
    {
        List<String> log = rig.takeLog();

        return log.subList(Math.max(0, log.size() - 5), log.size()).toString();
    }
}
