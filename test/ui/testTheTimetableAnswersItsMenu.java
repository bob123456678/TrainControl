package ui;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Mouse;
import support.Reflect;

/**
 * The timetable's right-click menu and its Execute button, used as the operator uses them: a right-click on an entry's
 * row of the Timetable tab, an item of the menu that opens, and the real question answered.
 *
 * Each claim reads what the door did: the timetable in the model, the rows the tab shows, the setup saved in the
 * layout's folder, and the sentence the door said.  The entries are this class's own, two journeys of a locomotive it
 * adds, over track of the frozen railway.
 *
 * MUTATION: each claim names the line it rests on; see its javadoc.
 *
 * @author Adam
 */
public class testTheTimetableAnswersItsMenu
{
    private static final String TRAIN = "TT menu train";

    /** Where the run starts, a platform of the frozen railway, and where it ends, a way off through its switches. */
    private static final String PLATFORM = "BottomMainC";
    private static final String DESTINATION = "BottomInnerOtherside";

    private static final long PATIENCE_MS = 10000;

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the timetable tab needs a display");

        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

        model = support.TestStation.simulatedWithWindowInDebug();

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "the model has no window");

        for (int turn = 0; turn < 2; turn++) SwingUtilities.invokeAndWait(() -> { });

        if (ui.getActiveDiagramConfiguration() == null)
        {
            final String active = ui.getAutonomySession() == null ? null
                : ui.getAutonomySession().getStore().getActiveConfiguration();

            if (active == null) throw new SkipException("no autonomy configuration on the snapshot");

            SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(active, false));

            assertTrue(Components.waitFor(() -> ui.getActiveDiagramConfiguration() != null, PATIENCE_MS),
                "precondition: the snapshot's configuration did not load");
        }

        if (model.getLocByName(TRAIN) == null) model.newMM2Locomotive(TRAIN, 66);

        model.getLocByName(TRAIN).setPreferredSpeed(30);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (ui != null)
            {
                final TrainControlUI closing = ui;

                SwingUtilities.invokeAndWait(() -> closing.dispose());
            }

            if (model != null)
            {
                model.deleteLoc(TRAIN);
                model.stop();
            }
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    /**
     * Change Delay on an entry, answered with a number of seconds, sets that entry's delay and no other.
     *
     * MUTATION: in `TimetableTab.updateTimetableDelay`, `Long.parseLong(input) * 1000` to `Long.parseLong(input) * 100`.
     */
    @Test
    public void testChangeDelaySetsTheTypedDelayOnThatEntry() throws Exception
    {
        List<TimetablePath> entries = twoEntries(true);

        final long firstWas = entries.get(0).getSecondsToNext();

        try (Answering answering = Answering.start(message -> Answering.type("7")))
        {
            press(onRow(1), "timetable.ui.menuChangeDelay");

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), "Change Delay asked nothing");

            assertEquals(answering.asked().get(0), I18n.t("timetable.ui.enterDelaySecondsBeforeRouteExecutes"));

            assertTrue(Components.waitFor(() -> entries.get(1).getSecondsToNext() == 7000, PATIENCE_MS),
                "the second entry's delay is " + entries.get(1).getSecondsToNext() + " ms after 7 seconds were typed");
        }

        assertEquals(entries.get(0).getSecondsToNext(), firstWas, "Change Delay on the second entry changed the first");
    }

    /**
     * Change Delay answered with no whole number of seconds, or more than it takes, says what it takes and changes
     * nothing; spaces around a number do no harm (OB-651).
     *
     * MUTATION: in `TimetableTab.updateTimetableDelay`, leave out the check, or the `trim()` after it.
     */
    @Test
    public void testChangeDelayRefusesWhatIsNoNumberOfSeconds() throws Exception
    {
        List<TimetablePath> entries = twoEntries(true);
        final String prompt = I18n.t("timetable.ui.enterDelaySecondsBeforeRouteExecutes");

        for (String typed : new String[] {"abc", "5.5", "", "-7", "99999999999999999"})
        {
            entries.get(1).setSecondsToNext(3000);

            try (Answering answering = Answering.start(message -> prompt.equals(message) ? Answering.type(typed)
                : Answering.pressAt(0)))
            {
                press(onRow(1), "timetable.ui.menuChangeDelay");

                assertTrue(answering.awaitAsked(2, PATIENCE_MS), "\"" + typed + "\" was refused with no word");
                assertEquals(answering.asked().get(1), I18n.f("timetable.ui.errorDelayOutOfRange", "999999"));
                Components.settle();
            }

            assertEquals(entries.get(1).getSecondsToNext(), 3000, "\"" + typed + "\" changed the delay");
        }

        try (Answering answering = Answering.start(message -> Answering.type(" 5 ")))
        {
            press(onRow(1), "timetable.ui.menuChangeDelay");

            assertTrue(Components.waitFor(() -> entries.get(1).getSecondsToNext() == 5000, PATIENCE_MS), "\" 5 \" was not"
                + " taken: " + answering.asked());
        }
    }

    /**
     * An entry not yet run says so in the user's language (OB-651).
     *
     * MUTATION: in `TimetableTab.repaintTimetable`, write the words in the code.
     */
    @Test
    public void testAnEntryNotYetRunSaysSoInTheUsersLanguage() throws Exception
    {
        twoEntries(true);

        final java.util.Locale language = I18n.getLocale();

        try
        {
            I18n.setLocale(java.util.Locale.GERMAN);
            twoEntries(false);

            assertTrue(Components.waitFor(() -> pendingOn(1).equals("Wartet auf Start +6s"), PATIENCE_MS), "in German the"
                + " entry says " + pendingOn(1));
        }
        finally
        {
            I18n.setLocale(language);
        }
    }

    /**
     * Delete Entry, answered Yes, takes that entry out of the timetable and off the tab, and leaves the other.
     *
     * MUTATION: in `TimetableTab.deleteTimetableEntry`, take out `layout.removeTimetableEntry(...)`.
     */
    @Test
    public void testDeleteEntryAnsweredYesRemovesThatEntry() throws Exception
    {
        List<TimetablePath> entries = twoEntries(true);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            press(onRow(1), "timetable.ui.menuDeleteEntry");

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), "Delete Entry asked nothing");

            assertEquals(answering.asked().get(0), I18n.f("timetable.ui.confirmRemoveEntryContinue", 2, entries.get(1)),
                "Delete Entry did not name the entry it removes");

            assertTrue(Components.waitFor(() -> railway().getTimetable().size() == 1, PATIENCE_MS),
                "Delete Entry answered Yes left " + railway().getTimetable().size() + " entries");
        }

        assertSame(railway().getTimetable().get(0), entries.get(0), "Delete Entry on the second entry removed the first");

        assertTrue(Components.waitFor(() -> rows() == 1, PATIENCE_MS), "the tab still shows " + rows() + " rows");
    }

    /**
     * Delete Entry, answered No, removes nothing.
     *
     * MUTATION: in `TimetableTab.deleteTimetableEntry`, the `if (dialogResult != JOptionPane.YES_OPTION) return;`
     * after the question to `if (false) return;`.
     */
    @Test
    public void testDeleteEntryAnsweredNoRemovesNothing() throws Exception
    {
        List<TimetablePath> entries = twoEntries(true);

        pressAnsweredNo(0, "timetable.ui.menuDeleteEntry", "Delete Entry asked nothing");

        assertEquals(railway().getTimetable(), entries, "Delete Entry answered No changed the timetable");
    }

    /**
     * Restart Timetable, answered Yes, marks every entry as not yet run, so the next run starts from the top.
     *
     * MUTATION: in `TimetableTab.restartTimetable`, take out `this.ui.getModel().getAutoLayout().resetTimetable();`.
     */
    @Test
    public void testRestartTimetableMarksEveryEntryUnrun() throws Exception
    {
        restartsFromTheTop(-1);
    }

    /** Restart Timetable answered Yes over two entries run, entry `unrun` (none at -1) marked as not yet run again. */
    private void restartsFromTheTop(int unrun) throws Exception
    {
        List<TimetablePath> entries = twoEntries(true);

        if (unrun >= 0) entries.get(unrun).setExecutionTime(0);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            press(onRow(0), "timetable.ui.menuRestartTimetable");

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), "Restart Timetable asked nothing");

            assertEquals(answering.asked().get(0), I18n.t("timetable.ui.confirmRestartMarkEntriesUnvisited"));

            assertTrue(Components.waitFor(() -> !entries.get(0).isExecuted() && !entries.get(1).isExecuted(), PATIENCE_MS),
                "Restart Timetable answered Yes left an entry marked as run");
        }

        assertEquals(railway().getUnfinishedTimetablePathIndex(), 0, "the next run would not start from the first entry");
    }

    /**
     * Restart Timetable over a timetable nothing has run yet says it is already reset, and asks nothing.
     *
     * MUTATION: in `TimetableTab.restartTimetable`, `noneMatch(TimetablePath::isExecuted)` to
     * `allMatch(TimetablePath::isExecuted)`.
     */
    @Test
    public void testRestartOfAnUnrunTimetableSaysItIsAlreadyReset() throws Exception
    {
        twoEntries(false);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            press(onRow(0), "timetable.ui.menuRestartTimetable");

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), "Restart Timetable said nothing");

            Components.settle();

            assertEquals(answering.asked(), Arrays.asList(I18n.t("timetable.ui.infoTimetableAlreadyReset")),
                "Restart Timetable over an unrun timetable did not say it is already reset, or asked as well");
        }
    }

    /**
     * Restart Timetable when the first entry has not run but a later one has, as a resume after Force End Autonomy can
     * leave it, asks, and answered Yes marks every entry as not yet run (FR-335).
     *
     * MUTATION: in `TimetableTab.restartTimetable`, `entries.stream().noneMatch(TimetablePath::isExecuted)` to
     * `!entries.get(0).isExecuted()`.
     */
    @Test
    public void testRestartWithALaterEntryRunAsksAndMarksEveryEntryUnrun() throws Exception
    {
        restartsFromTheTop(0);
    }

    /**
     * Restart Timetable when the first entry has run but the second has not, as a Graceful Stop leaves it, asks, and
     * answered Yes marks every entry as not yet run (FR-335).
     *
     * MUTATION: in `TimetableTab.restartTimetable`, `entries.stream().noneMatch(TimetablePath::isExecuted)` to
     * `!entries.get(entries.size() - 1).isExecuted()`.
     */
    @Test
    public void testRestartAfterAGracefulStopAsksAndMarksEveryEntryUnrun() throws Exception
    {
        restartsFromTheTop(1);
    }

    /**
     * A journey captured after Restart Timetable is recorded with no delay, as the tab shows once the timetable is
     * restarted again: the entry before it has not run (OB-638).
     *
     * MUTATION: take the gap after every entry in `TimetableRun.addTimetableEntry`.
     */
    @Test
    public void testAJourneyCapturedAfterRestartTimetableHasNoDelay() throws Exception
    {
        final List<Edge> way = timetableFromThePlatform();

        restartsFromTheTop(-1);
        powerOn();
        railway().setTimetableCapture(true);

        try
        {
            assertTrue(railway().executePath(way, model.getLocByName(TRAIN), 30, null), "precondition: the train did not go");
        }
        finally
        {
            railway().setTimetableCapture(false);
        }

        assertTrue(Components.waitFor(() -> rows() == 3, PATIENCE_MS), "the journey was not captured: " + rows() + " rows");

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            press(onRow(2), "timetable.ui.menuRestartTimetable");

            assertTrue(Components.waitFor(() -> !railway().getTimetable().get(2).isExecuted(), PATIENCE_MS),
                "precondition: the captured entry was not marked as not yet run: " + answering.asked());
        }

        final String shown = Components.waitFor(() -> pendingOn(2).startsWith("Pending"), PATIENCE_MS) ? pendingOn(2) : null;

        assertEquals(shown, "Pending Start +0s", "the delay shown for the captured journey");
    }

    /** What the tab shows for when that row's entry runs. */
    private static String pendingOn(int row)
    {
        return Components.onTheEventThread(() -> String.valueOf(timetableTable().getValueAt(row, 4)));
    }

    /**
     * Clear Timetable, answered Yes, empties the timetable, the tab, and the timetable saved in the layout's setup.
     *
     * MUTATION: in `TimetableTab.clearTimetable`, `keeping.clearTheTimetable();` to `if (false)
     * keeping.clearTheTimetable();` (taking the call out altogether does not compile: the `catch` after it names an
     * exception nothing then throws).
     */
    @Test
    public void testClearTimetableAnsweredYesEmptiesItAndTheSavedSetup() throws Exception
    {
        twoEntries(true);

        assertTrue(savedEntries() > 0, "precondition: the setup in the layout's folder holds no timetable to clear");

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            press(onRow(0), "timetable.ui.menuClearTimetable");

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), "Clear Timetable asked nothing");

            assertEquals(answering.asked().get(0), I18n.t("timetable.ui.confirmRemoveAllEntries"));

            assertTrue(Components.waitFor(() -> railway().getTimetable().isEmpty(), PATIENCE_MS),
                "Clear Timetable answered Yes left " + railway().getTimetable().size() + " entries");

            assertTrue(Components.waitFor(() -> rows() == 0, PATIENCE_MS), "the tab still shows " + rows() + " rows");

            assertTrue(Components.waitFor(() -> savedEntries() == 0, PATIENCE_MS), "the setup saved in the layout's"
                + " folder still holds " + savedEntries() + " timetable entries, which come back at the next load");
        }
    }

    /**
     * Clear Timetable, answered No, changes nothing.
     *
     * MUTATION: in `TimetableTab.clearTimetable`, the `if (dialogResult != JOptionPane.YES_OPTION) return;` after the
     * question to `if (false) return;`.
     */
    @Test
    public void testClearTimetableAnsweredNoChangesNothing() throws Exception
    {
        List<TimetablePath> entries = twoEntries(true);

        pressAnsweredNo(0, "timetable.ui.menuClearTimetable", "Clear Timetable asked nothing");

        assertEquals(railway().getTimetable(), entries, "Clear Timetable answered No changed the timetable");
    }

    /**
     * Execute Timetable with no entries says there are none, and the button can be pressed again.
     *
     * MUTATION: in `executeTimetableActionPerformed`, take out the `giveBackTheRunButtons(false);` after the
     * no-entries message.
     */
    @Test
    public void testExecuteTimetableWithNoEntriesSaysSo() throws Exception
    {
        railway().setTimetable(new ArrayList<>());

        final AbstractButton execute = executeButton();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            Components.select(execute);

            Components.press(execute);

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), "Execute Timetable said nothing");

            assertEquals(answering.asked().get(0), I18n.t("timetable.ui.errorNoEntriesCaptureCommandsFirst"));

            Components.settle();
        }

        assertTrue(Components.onTheEventThread(execute::isEnabled), "Execute Timetable is greyed after saying there is"
            + " nothing to run, and nothing gives it back");
    }

    /**
     * Execute Timetable, with the train of the first entry somewhere other than where that entry starts, says where to
     * put it, and starts nothing.
     *
     * MUTATION: in `TrainControlUI.executeTimetableActionPerformed`, `if (notThere != null)` to `if (false)`.
     */
    @Test
    public void testExecuteTimetableWithATrainAwayFromItsStartSaysWhereItMustGo() throws Exception
    {
        List<TimetablePath> entries = twoEntries(false);

        // Off the railway, wherever an earlier claim left it
        Point standing = railway().getLocomotiveLocation(model.getLocByName(TRAIN));

        if (standing != null) railway().moveLocomotive(null, standing.getName(), false);

        assertTrue(railway().getLocomotiveLocation(model.getLocByName(TRAIN)) == null,
            "precondition: the train stands on the railway, so it may be at its start");

        final String start = (String) Components.onTheEventThread(() -> timetableTable().getValueAt(0, 2));

        final String facing = entries.get(0).getStart().getCopyFacing();

        final String expected = facing == null
            ? I18n.f("timetable.ui.infoLocomotiveMustBeMovedToStart", TRAIN, start)
            : I18n.f("timetable.ui.infoLocomotiveMustBeMovedToStartFacing", TRAIN, start, I18n.t("autosetup.ui.facing"
                + facing));

        final AbstractButton execute = executeButton();

        // Yes to the warning about armed conditional routes, which the snapshot's routes may raise first; OK to the rest
        try (Answering answering = yesToTheArmedRoutes())
        {
            Components.select(execute);

            Components.press(execute);

            assertTrue(Components.waitFor(() -> answering.asked().contains(expected), PATIENCE_MS),
                "Execute Timetable did not say where the train must be put: " + answering.asked());

            Components.settle();
        }

        assertTrue(railway().getActiveLocomotives().isEmpty(), "Execute Timetable sent a train after saying the first"
            + " one is not at its start: " + railway().getActiveLocomotives());

        assertTrue(Components.onTheEventThread(execute::isEnabled), "Execute Timetable is greyed after its refusal");
    }

    /**
     * Execute Timetable runs the timetable to its end on the simulated railway: the train arrives where its entry ends,
     * and every switch and signal on its way reads as its path set it, but for one that guards a platform with a train
     * at it: that is red again once the trip is over (D531).
     *
     * MUTATION: in `Layout`, where an edge's accessories are configured, `commanded = acc.setState(state);` to
     * `commanded = true;`.
     */
    @Test
    public void testExecuteTimetableSetsTheSwitchesOnItsWay() throws Exception
    {
        final List<Edge> way = runFromThePlatform();

        final Point end = way.get(way.size() - 1).getEnd();

        assertEquals(railway().getLocomotiveLocation(model.getLocByName(TRAIN)), end, "the train is not where its entry"
            + " ends");

        for (Map.Entry<String, Accessory.accessorySetting> c : settingsAlong(way).entrySet())
        {
            final Accessory set = model.getAccessoryByName(c.getKey());

            assertEquals(set.isSwitched(), Accessory.isThrow(c.getValue())
                || railway().locks().protectsAnOccupiedSquare(set), c.getKey() + " was not set "
                + c.getValue() + " by the timetable's run along " + railway().pathToString(way));
        }
    }

    /**
     * The journey a timetable runs is counted in the statistics: one more journey for the train, and a visit to where
     * it ended.
     *
     * MUTATION: in `Journeys.executePath`, take out `loc.incrementNumPaths();`.
     */
    @Test
    public void testExecuteTimetableCountsTheJourneyInTheStatistics() throws Exception
    {
        final Locomotive train = model.getLocByName(TRAIN);

        final int journeys = train.getNumPaths();

        final List<Edge> way = runFromThePlatform();

        assertEquals((int) train.getNumPaths(), journeys + 1, "the statistics did not count the timetable's journey");

        assertTrue(railway().routes().getVisitHistory().containsKey(way.get(way.size() - 1).getEnd().getName()), "the"
            + " statistics did not record the visit to where the journey ended");
    }

    /**
     * MT-1001 step 3: with Toggle specified routes ticked and only R1 listed, R1 switched off and R2 on by hand, Execute
     * Timetable switches R1 on again and R2 off, as their right-click menus read once the run is over.
     *
     * MUTATION: leave the `applyAutonomyRouteActivations()` call out of `RunControl.takeTheClaim` and this fails.
     */
    @Test
    public void testExecuteTimetableHoldsToTheRouteListOverTheHandSwitches() throws Exception
    {
        support.RouteListDoors.HandSwitched.runAndRead(ui, true, "Execute Timetable", () -> runFromThePlatform());
    }

    /**
     * Execute Timetable, answered No to the warning about an armed route, starts nothing and gives the button back:
     * declining the warning once left it greyed for the session.
     *
     * MUTATION: in `executeTimetableActionPerformed`, take out the `giveBackTheRunButtons(false);` after
     * `!conditionalRoutesAccepted(this)`.
     */
    @Test
    public void testExecuteTimetableDeclinedAtTheArmedRouteWarningGivesTheButtonBack() throws Exception
    {
        twoEntries(false);

        final String armed = "TT menu armed";

        assertTrue(model.newRoute(armed, new ArrayList<>(), 0, org.traincontrol.base.Route.s88Triggers.CLEAR_THEN_OCCUPIED,
            false, null), "precondition: no route made");

        ((org.traincontrol.marklin.MarklinRoute) model.getRoute(armed)).enable();

        // Asked once a session: forget an earlier Yes
        Reflect.set(TrainControlUI.class, ui, "conditionalRouteWarningShown", false);

        powerOn();

        final AbstractButton execute = executeButton();

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.no"))))
        {
            Components.select(execute);

            Components.press(execute);

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), "Execute Timetable did not ask about the armed route");

            assertEquals(answering.asked().get(0), I18n.t("route.ui.confirmConditionalRoutesActiveProceed"));

            Components.settle();
        }
        finally
        {
            model.deleteRoute(armed);
        }

        assertTrue(railway().getActiveLocomotives().isEmpty(), "Execute Timetable sent a train after No");

        assertTrue(Components.onTheEventThread(execute::isEnabled), "Execute Timetable is greyed after the warning was"
            + " declined, and nothing gives it back");
    }

    /**
     * Execute Timetable pressed while the trains are still stopping says to wait, starts nothing, and keeps the button.
     *
     * MUTATION: in `executeTimetableActionPerformed`, take out the `giveBackTheRunButtons(false);` after the
     * `WAIT_FOR_THE_TRAINS` message.
     */
    @Test
    public void testExecuteTimetableWhileTheTrainsRunSaysToWait() throws Exception
    {
        twoEntries(false);

        powerOn();

        final AbstractButton execute = executeButton();

        Reflect.setRun(ui, "stagingFlowActive", true);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            pressTheHandler();

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), "Execute Timetable said nothing while the trains run");

            assertEquals(answering.asked().get(0), I18n.t("autolayout.ui.errorWaitForActiveLocomotivesToStop"));

            Components.settle();
        }
        finally
        {
            Reflect.setRun(ui, "stagingFlowActive", false);
        }

        // Grayed while the trains run (D420); the run's end gives it back, as Return Home's end turn does
        SwingUtilities.invokeAndWait(ui::refreshWhatWaitsForTheTrains);

        assertTrue(railway().getActiveLocomotives().isEmpty(), "Execute Timetable sent a train while others were still"
            + " stopping");

        assertTrue(Components.onTheEventThread(execute::isEnabled), "Execute Timetable is greyed after saying to wait");
    }

    /**
     * Graceful Stop pressed once Execute Timetable has offered it, before its run starts, is seen by the run: no train
     * is sent, Start comes back, Graceful Stop is grayed and nothing is said.  The hook holds the run's thread there
     * until the stop's worker is done.
     *
     * MUTATION: in `claimTheRunPastTheGate`, take out the `claimTheRun` and its refusal, and drop the
     * `gracefulStops` comparison in `executeTimetableInternal`: the train goes.
     */
    @Test
    public void testAStopJustAfterExecuteTimetableOffersItRunsNothing() throws Exception
    {
        timetableFromThePlatform();

        final TimetablePath entry = railway().getTimetable().get(0);
        final Point before = railway().getLocomotiveLocation(model.getLocByName(TRAIN));
        final AbstractButton execute = executeButton();
        final List<Object> stop = java.util.Collections.synchronizedList(new ArrayList<>());

        powerOn();

        // On the run's thread: the stop as its door takes it, and its worker waited out
        Reflect.set(TrainControlUI.class, null, "beforeATimetableRuns", (Runnable) () ->
        {
            try
            {
                stop.add(Components.onTheEventThread(() ->
                {
                    try
                    {
                        ui.requestStopAutonomy();
                        return "taken";
                    }
                    catch (Exception refused)
                    {
                        return refused.getMessage();
                    }
                }));
                stop.add(Components.waitFor(() -> !Boolean.TRUE.equals(field("stopUnderWay")), PATIENCE_MS));
            }
            catch (RuntimeException | AssertionError e)
            {
                stop.add(e);
            }
        });

        final List<String> asked;

        try (Answering answering = yesToTheArmedRoutes())
        {
            Components.select(execute);
            Components.press(execute);

            assertTrue(Components.waitFor(() -> Components.onTheEventThread(execute::isEnabled), 60000),
                "the timetable did not finish");

            Components.settle();
            asked = new ArrayList<>(answering.asked());
        }
        finally
        {
            Reflect.set(TrainControlUI.class, null, "beforeATimetableRuns", null);
        }

        asked.remove(I18n.t("route.ui.confirmConditionalRoutesActiveProceed"));

        assertEquals(stop, Arrays.asList("taken", true), "precondition: the stop was not taken, or its worker did not"
            + " finish, while the run waited");
        assertTrue(!entry.isExecuted() && railway().getActiveLocomotives().isEmpty()
            && before.equals(railway().getLocomotiveLocation(model.getLocByName(TRAIN))),
            "Graceful Stop was pressed once Execute Timetable offered it, and its run sent the train all the same");
        assertTrue(Components.onTheEventThread(() -> ((AbstractButton) field("startAutonomy")).isEnabled()
            && !((AbstractButton) field("gracefulStop")).isEnabled()), "the buttons did not come back after the stop");
        assertTrue(asked.isEmpty(), "the timetable that stopped said " + asked);
    }

    /** A field of the window, by name. */
    private static Object field(String name)
    {
        try
        {
            return Reflect.get(TrainControlUI.class, ui, name);
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /**
     * A failure while Execute Timetable prepares the run is logged, starts nothing, and gives the button back.
     *
     * MUTATION: in `executeTimetableActionPerformed`, take out the `giveBackTheRunButtons(false);` under
     * `if (claim == 0)`; or move `railway.runs().claimTheRun(staging)` above the gate's try, so a failing gate keeps the claim.
     */
    @Test
    public void testExecuteTimetableWhoseGateFailsStartsNothingAndGivesTheButtonBack() throws Exception
    {
        final List<Edge> way = timetableFromThePlatform();

        powerOn();

        // Non-atomic over unmeasured track and trains: the gate has to write the safe setting, and say so in the log
        railway().setAtomicRoutes(false);

        final String boom = "TT menu gate failure";

        final String key = I18n.t("autolayout.warnAtomicRoutesKeptOn");

        final String prefix = key.substring(0, key.indexOf("{0}"));

        final List<String> logged = java.util.Collections.synchronizedList(new ArrayList<>());

        final java.util.logging.Logger logger = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());

        final java.util.logging.Handler failing = new java.util.logging.Handler()
        {
            @Override
            public void publish(java.util.logging.LogRecord record)
            {
                if (record.getMessage() != null && record.getMessage().startsWith(prefix) && logged.isEmpty())
                {
                    logged.add(record.getMessage());

                    throw new IllegalStateException(boom);
                }
            }

            @Override
            public void flush()
            {
            }

            @Override
            public void close()
            {
            }
        };

        final AbstractButton execute = executeButton();

        assertTrue(!railway().fit().unmeasuredTrackThatCouldBeReleased().isEmpty(), "precondition: every track has a length,"
            + " so the gate has nothing to say");

        logger.addHandler(failing);

        try (Answering answering = yesToTheArmedRoutes())
        {
            Components.select(execute);

            Components.press(execute);

            assertTrue(Components.waitFor(() -> !logged.isEmpty(), PATIENCE_MS), "the gate did not fail, or was not"
                + " logged: " + answering.asked());

            Components.settle();
        }
        finally
        {
            logger.removeHandler(failing);
        }

        assertTrue(railway().getActiveLocomotives().isEmpty() && !way.isEmpty(), "Execute Timetable ran after its gate"
            + " failed");

        assertTrue(Components.onTheEventThread(execute::isEnabled), "Execute Timetable is greyed after its gate failed");

        assertFalse(railway().isRunning(), "the failed gate left the railway claimed with no run");
    }

    /**
     * Execute Timetable holds the run buttons from its claim to its run's end (FR-331): Start, Execute Timetable and
     * Return Home grayed with Graceful Stop offered while it runs; then Start and Execute Timetable given back, Graceful
     * Stop grayed, and the railway free for the next run.
     *
     * MUTATION: in `TrainControlUI.giveBackTheRunButtons`, drop `this.startAutonomy.setEnabled(true);`.
     */
    @Test
    public void testATimetableRunHoldsTheRunButtonsUntilItEnds() throws Exception
    {
        final List<Boolean> during = java.util.Collections.synchronizedList(new ArrayList<>());

        final Runnable hook = () -> during.addAll(Components.onTheEventThread(() ->
        {
            List<Boolean> now = new ArrayList<>(runButtons());
            now.add(((AbstractButton) field("returnHomeButton")).isEnabled());
            return now;
        }));

        Reflect.set(TrainControlUI.class, null, "beforeATimetableRuns", hook);

        try
        {
            runFromThePlatform();
        }
        finally
        {
            Reflect.set(TrainControlUI.class, null, "beforeATimetableRuns", null);
        }

        Components.settle();

        assertEquals(during, Arrays.asList(false, true, false, false), "the run buttons while the timetable ran (Start,"
            + " Graceful Stop, Execute Timetable, Return Home)");
        assertEquals(runButtons(), AT_REST, "the run buttons once the timetable ended (Start, Graceful Stop, Execute"
            + " Timetable)");
        assertFalse(railway().isRunning(), "the timetable's run still holds the railway once it ended");
    }

    /**
     * A program's runLocomotives() between Execute Timetable's claim and its run is refused, and the timetable runs as
     * pressed (FR-331): a script racing a click does not take the click's run.
     *
     * MUTATION: in `RunControl.claimTheRun`, drop `owner.isRunning() || `.
     */
    @Test
    public void testAProgramsStartInExecuteTimetablesGapIsRefused() throws Exception
    {
        final int[] claims = {-1, -1};

        Reflect.set(TrainControlUI.class, null, "beforeATimetableRuns", (Runnable) () ->
        {
            try
            {
                claims[0] = (Integer) Reflect.get(Layout.class, railway(), "claims");
                railway().runLocomotives();
                claims[1] = (Integer) Reflect.get(Layout.class, railway(), "claims");
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        try
        {
            runFromThePlatform();
        }
        finally
        {
            Reflect.set(TrainControlUI.class, null, "beforeATimetableRuns", null);
        }

        Components.settle();

        assertTrue(claims[0] > 0, "precondition: the program's start was not made in the timetable's gap");
        assertEquals(claims[1], claims[0], "a program's start was given the railway Execute Timetable had claimed");
        assertEquals(runButtons(), AT_REST, "the run buttons once the timetable ended (Start, Graceful Stop, Execute"
            + " Timetable)");
    }

    /**
     * Force End Autonomy just after Execute Timetable's claim, with the power turned off, runs nothing: the entry stays
     * unrun, the train where it stood, the buttons at rest and the railway free (FR-330, FR-331).
     *
     * MUTATION: in `TrainControlUI.giveBackTheRunButtons`, drop `this.executeTimetable.setEnabled(true);`.
     */
    @Test
    public void testForceEndJustAfterExecuteTimetableRunsNothing() throws Exception
    {
        timetableFromThePlatform();

        final TimetablePath entry = railway().getTimetable().get(0);
        final Point before = railway().getLocomotiveLocation(model.getLocByName(TRAIN));
        final List<Object> ended = java.util.Collections.synchronizedList(new ArrayList<>());
        final List<String> asked;

        powerOn();

        Reflect.set(TrainControlUI.class, null, "beforeATimetableRuns", (Runnable) () ->
        {
            try
            {
                Reflect.method(MarklinControlStation.class, "setPowerState", boolean.class).invoke(model, false);
                ended.add(model.waitForPowerState(false, PATIENCE_MS));
                Components.onTheEventThread(() -> Reflect.method(TrainControlUI.class, "forceEndAutonomy").invoke(ui));
                ended.add(Components.waitFor(() -> !Boolean.TRUE.equals(field("stopUnderWay")), PATIENCE_MS));
            }
            catch (Exception | AssertionError e)
            {
                ended.add(e);
            }
        });

        try (Answering answering = yesToTheArmedRoutes())
        {
            pressTheHandler();

            assertTrue(Components.waitFor(() -> ended.size() == 2 && runButtons().equals(AT_REST),
                60000), "the timetable did not finish after Force End: " + ended);

            Components.settle();
            asked = new ArrayList<>(answering.asked());
        }
        finally
        {
            Reflect.set(TrainControlUI.class, null, "beforeATimetableRuns", null);
            Reflect.method(MarklinControlStation.class, "setPowerState", boolean.class).invoke(model, true);
            powerOn();
        }

        assertEquals(ended, Arrays.asList(true, true), "precondition: the power did not go off, or the stop's worker did"
            + " not finish");
        assertTrue(asked.contains(I18n.t("autosetup.ui.confirmForceEnd")), "precondition: Force End did not ask: "
            + asked);
        assertTrue(!entry.isExecuted() && before.equals(railway().getLocomotiveLocation(model.getLocByName(TRAIN))),
            "the timetable ran after Force End was pressed just after Execute Timetable");
        assertEquals(runButtons(), AT_REST, "the run buttons after Force End (Start, Graceful Stop, Execute Timetable)");
        assertFalse(railway().isRunning(), "Execute Timetable's claim still holds the railway after Force End");
    }

    /**
     * Execute Timetable pressed twice in one moment runs once: the second press says to wait, and the run's end gives
     * the buttons back with the railway free (FR-331).
     *
     * MUTATION: in `executeTimetableActionPerformed`, drop the `isAutonomyBusy()` refusal and the `if (claim == 0)`
     * refusal after `claimTheRunPastTheGate`.
     */
    @Test
    public void testExecuteTimetablePressedTwiceAtOnceRunsOnce() throws Exception
    {
        final java.util.concurrent.atomic.AtomicInteger runs = new java.util.concurrent.atomic.AtomicInteger();
        final List<String> asked = pressedTwiceAtOnce("executeTimetableActionPerformed", runs::incrementAndGet,
            answering -> { });

        assertEquals(runs.get(), 1, "two presses at once ran the timetable " + runs.get() + " times");
        assertEquals(asked, java.util.Collections.singletonList(I18n.t(
            "autolayout.ui.errorWaitForActiveLocomotivesToStop")), "the second press did not say to wait, once");
        assertEquals(runButtons(), AT_REST, "the run buttons once the timetable ended (Start, Graceful Stop, Execute"
            + " Timetable)");
    }

    /**
     * A second press refused while the first press's run goes on leaves Execute Timetable grayed: the run, not the
     * refusal, decides whether it is offered (D420).
     *
     * MUTATION: in `executeTimetableActionPerformed`'s `isAutonomyBusy()` refusal, put back
     * `this.executeTimetable.setEnabled(true);` for `giveBackTheRunButtons(false);`.
     */
    @Test
    public void testExecuteTimetableRefusedDuringItsRunStaysGrayed() throws Exception
    {
        refusedWhileTheRunIsHeld("executeTimetableActionPerformed", "the second press did not say to wait",
            "the second press was refused");
    }

    /**
     * Start pressed in the moment Execute Timetable is, and refused while the timetable's run is on, stays grayed with
     * Graceful Stop offered; the run gives it back at its end (D431).
     *
     * MUTATION: in `startAutonomyActionPerformed`'s give-back on a refusal, light Start without asking `gracefulStop`.
     */
    @Test
    public void testStartRefusedDuringATimetableRunStaysGrayed() throws Exception
    {
        refusedWhileTheRunIsHeld("startAutonomyActionPerformed", "Start pressed with the timetable did not say why not",
            "Start was refused");
    }

    /**
     * Execute Timetable and the handler `second` pressed at once, the first run held before its timetable starts: the
     * second press says why not (else `unsaid`), and while the run is on only Graceful Stop is offered.
     */
    private static void refusedWhileTheRunIsHeld(String second, String unsaid, String when) throws Exception
    {
        final java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);

        try
        {
            pressedTwiceAtOnce(second, awaiting(held), answering ->
            {
                assertTrue(answering.awaitAsked(1, PATIENCE_MS), unsaid);
                Components.settle();
                assertEquals(runButtons(), Arrays.asList(false, true, false), "the run buttons once " + when + ", the"
                    + " first run still on (Start, Graceful Stop, Execute Timetable): " + answering.asked());
                held.countDown();
            });
        }
        finally
        {
            held.countDown();
        }
    }

    /** A run's hook that holds it until `held` is counted down, or the patience runs out. */
    private static Runnable awaiting(java.util.concurrent.CountDownLatch held)
    {
        return () ->
        {
            try
            {
                held.await(PATIENCE_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        };
    }

    /**
     * Presses Execute Timetable, then the handler `second`, in one event-thread turn with `beforeTheRun` as the run's
     * hook, answering OK; `meanwhile` looks before the run is waited out with the buttons back.  Gives what was asked.
     */
    private static List<String> pressedTwiceAtOnce(String second, Runnable beforeTheRun,
        java.util.function.Consumer<Answering> meanwhile) throws Exception
    {
        timetableFromThePlatform();

        final TimetablePath entry = railway().getTimetable().get(0);
        final Object warned = field("conditionalRouteWarningShown");

        powerOn();

        Reflect.set(TrainControlUI.class, null, "beforeATimetableRuns", (Runnable) beforeTheRun);
        Reflect.set(TrainControlUI.class, ui, "conditionalRouteWarningShown", true);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            Components.onTheEventThread(() ->
            {
                for (String handler : new String[] {"executeTimetableActionPerformed", second})
                {
                    Reflect.method(TrainControlUI.class, handler, java.awt.event.ActionEvent.class).invoke(ui,
                        new Object[] {null});
                }
                return null;
            });

            meanwhile.accept(answering);

            assertTrue(Components.waitFor(() -> entry.isExecuted() && runButtons().equals(AT_REST), 60000), "the"
                + " timetable did not run to its end, or the buttons did not come back: " + answering.asked() + " "
                + runButtons());

            Components.settle();
            return new ArrayList<>(answering.asked());
        }
        finally
        {
            Reflect.set(TrainControlUI.class, null, "beforeATimetableRuns", null);
            Reflect.set(TrainControlUI.class, ui, "conditionalRouteWarningShown", warned);
        }
    }

    /** Start, Graceful Stop and Execute Timetable with no run on. */
    private static final List<Boolean> AT_REST = Arrays.asList(true, false, true);

    /** Whether Start, Graceful Stop and Execute Timetable are offered, read on the event thread. */
    private static List<Boolean> runButtons()
    {
        return Components.onTheEventThread(() -> Arrays.asList(((AbstractButton) field("startAutonomy")).isEnabled(),
            ((AbstractButton) field("gracefulStop")).isEnabled(), ((AbstractButton) field("executeTimetable"))
            .isEnabled()));
    }

    /**
     * A timetable run that gives up at an entry for no reason a sentence can name says which entry, and the button comes
     * back.  Another train stands on where the entry ends, so the move is refused until the run gives up.
     *
     * MUTATION: in `executeTimetableActionPerformed`, `stoppedAt + 1` to `stoppedAt` in the `errorTimetableStopped`
     * message.
     */
    @Test
    public void testTheTimetableThatGivesUpSaysWhichEntryItStoppedAt() throws Exception
    {
        final List<Edge> way = timetableFromThePlatform();

        powerOn();

        final String blocker = "TT menu blocker";

        if (model.getLocByName(blocker) == null) model.newMM2Locomotive(blocker, 67);

        model.getLocByName(blocker).setPreferredSpeed(30);

        assertTrue(railway().moveLocomotive(blocker, DESTINATION, false), "precondition: no train could be put on"
            + " the entry's destination");

        final long stuckWas = Layout.TIMETABLE_STUCK_MS;

        Layout.TIMETABLE_STUCK_MS = 1500;

        try
        {
            stopsSaying(I18n.f("autolayout.ui.errorTimetableStopped", 1), way);
        }
        finally
        {
            Layout.TIMETABLE_STUCK_MS = stuckWas;

            railway().moveLocomotive(null, DESTINATION, false);

            model.deleteLoc(blocker);
        }
    }

    /**
     * An error during an entry's journey, once the entry is marked as run, is said with that entry's number, whether it is
     * the last or another follows it (OB-774).
     *
     * MUTATION: in `executeTimetableActionPerformed` take the number from `getUnfinishedTimetablePathIndex`.
     */
    @Test
    public void testAnErrorDuringAnEntrySaysWhichEntryItStoppedAt() throws Exception
    {
        final org.traincontrol.base.Locomotive train = model.getLocByName(TRAIN);

        for (int more = 0; more < 2; more++)
        {
            final List<Edge> way = timetableFromThePlatform();
            if (more == 1) railway().setTimetable(new ArrayList<>(Arrays.asList(railway().getTimetable().get(0), new TimetablePath(train, way, 0))));
            powerOn();
            train.setCallback(Layout.CB_ROUTE_START, l -> { throw new IllegalStateException("probe"); });
            try
            {
                stopsSaying(I18n.f("autolayout.ui.errorTimetableStoppedBecause", 1, I18n.f("autolayout.errorTimetableExecutionFailed",
                    "java.lang.IllegalStateException: probe")), way);
            }
            finally
            {
                train.setCallback(Layout.CB_ROUTE_START, l -> { });
            }
        }
    }

    /** Presses Execute Timetable and waits for this message, the button given back and the run's end. */
    private static void stopsSaying(String said, List<Edge> way) throws Exception
    {
        final AbstractButton execute = executeButton();

        try (Answering answering = yesToTheArmedRoutes())
        {
            Components.select(execute);

            Components.press(execute);

            assertTrue(Components.waitFor(() -> answering.asked().contains(said), 60000), "the timetable did not say"
                + " where it stopped: " + answering.asked() + " for a path of " + way.size() + " edges");

            assertTrue(Components.waitFor(() -> Components.onTheEventThread(execute::isEnabled), PATIENCE_MS),
                "Execute Timetable is not given back after the run gave up");

            assertTrue(Components.waitFor(() -> !railway().isRunning(), PATIENCE_MS), "the run did not end");

            Components.settle();
        }
    }

    /**
     * The tab shows the timetable of the configuration loaded, and Capture what the railway does (OB-637): another
     * configuration chosen leaves no row of the first one's, choosing the first again brings its rows back, Stop Using
     * Autonomy empties the tab and unticks Capture, and a load after it shows the rows again.
     *
     * MUTATION: in `TrainControlUI.autonomySetupChanged`, take out `this.timetableTab.repaintTimetable();`.
     */
    @Test
    public void testTheTabFollowsTheConfigurationLoaded() throws Exception
    {
        final String first = ui.getActiveDiagramConfiguration();
        final String second = "TT menu other";
        final javax.swing.JToggleButton capture = (javax.swing.JToggleButton) field("timetableCapture");

        try (Answering answering = Answering.start(message ->
            message.equals(I18n.t("autosetup.ui.promptConfigurationName")) ? Answering.type(second) : null))
        {
            SwingUtilities.invokeLater(() -> ui.getAutonomyViewerPanel().newConfiguration());

            assertTrue(Components.waitFor(() -> ui.getAutonomySession().getStore().getConfigurationNames().contains(second),
                PATIENCE_MS), "precondition: no second configuration was made: " + answering.asked());

            Components.settle();
        }

        try
        {
            twoEntries(false);
            Components.select(capture);
            if (!Components.onTheEventThread(capture::isSelected)) Mouse.click(capture);
            assertTrue(Components.waitFor(() -> railway().isTimetableCapture(), PATIENCE_MS), "precondition: Capture did"
                + " not turn on");

            loaded(second);
            assertEquals(railway().getTimetable().size(), 0, "precondition: the new configuration has a timetable");
            assertTrue(Components.waitFor(() -> rows() == 0, PATIENCE_MS), "with " + second + " loaded the tab still"
                + " shows " + rows() + " rows of " + first + "'s");

            loaded(first);
            assertEquals(railway().getTimetable().size(), 2, "precondition: the timetable was not kept");
            assertTrue(Components.waitFor(() -> rows() == 2, PATIENCE_MS), "with " + first + " loaded again the tab shows "
                + rows() + " rows of its two");

            Components.onTheEventThread(() -> ui.autonomyLifecycle().unloadAutonomy());
            assertTrue(Components.waitFor(() -> rows() == 0 && !Components.onTheEventThread(capture::isSelected),
                PATIENCE_MS), "after Stop Using Autonomy the tab shows " + rows() + " rows, and Capture is ticked: "
                + Components.onTheEventThread(capture::isSelected));

            loaded(first);
            assertTrue(Components.waitFor(() -> rows() == 2, PATIENCE_MS), "loaded after Stop Using Autonomy, the tab"
                + " shows " + rows() + " rows of the two");
            assertEquals(Components.onTheEventThread(capture::isSelected), Boolean.valueOf(railway().isTimetableCapture()),
                "Capture does not say what the railway does");
        }
        finally
        {
            loaded(first);
            railway().setTimetableCapture(false);
            model.getAutonomySetup().deleteConfiguration(second);
            Components.settle();
        }
    }

    /** Loads a configuration as choosing it does, and waits until the window runs it. */
    private static void loaded(String name) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            ui.getAutonomyViewerPanel().load(name, false);
            return null;
        });

        assertTrue(Components.waitFor(() -> name.equals(ui.getActiveDiagramConfiguration()), PATIENCE_MS),
            "precondition: " + name + " did not load");

        Components.settle();
    }

    /**
     * The row under a right-click is what the window reports: its index and its entry, and nothing for a point past the
     * last row or no click at all.
     *
     * MUTATION: in `getTimetableIndexAtCursor`, `return -1;` to `return 0;`, and in `getTimetableEntryAtCursor`,
     * `.get(this.timetable.rowAtPoint(evt.getPoint()))` to `.get(0)`.
     */
    @Test
    public void testTheRowUnderTheCursorIsTheEntryTheWindowReports() throws Exception
    {
        final List<TimetablePath> entries = twoEntries(false);

        final JTable table = timetableTable();

        final java.awt.Rectangle second = Components.onTheEventThread(() -> table.getCellRect(1, 1, true));

        final java.awt.event.MouseEvent onSecond = clickAt(table, second.x + 4, (int) second.getCenterY());

        assertEquals(ui.getTimetableIndexAtCursor(onSecond), 1, "the second row's click reads another row");

        assertSame(ui.getTimetableEntryAtCursor(onSecond), entries.get(1), "the second row's click reads another entry");

        final java.awt.event.MouseEvent below = clickAt(table, second.x + 4, second.y + 20 * second.height);

        assertEquals(ui.getTimetableIndexAtCursor(below), -1, "a click below the last row reads a row");

        assertEquals(ui.getTimetableEntryAtCursor(below), null, "a click below the last row reads an entry");

        assertEquals(ui.getTimetableIndexAtCursor(null), -1, "no click reads a row");

        assertEquals(ui.getTimetableEntryAtCursor(null), null, "no click reads an entry");
    }

    private static java.awt.event.MouseEvent clickAt(JTable table, int x, int y)
    {
        return new java.awt.event.MouseEvent(table, java.awt.event.MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0,
            x, y, 1, true, java.awt.event.MouseEvent.BUTTON3);
    }

    /** Presses Execute Timetable's handler, which a greyed button would not take, on the event thread. */
    private static void pressTheHandler() throws Exception
    {
        Components.onTheEventThread(() -> Reflect.method(TrainControlUI.class, "executeTimetableActionPerformed",
            java.awt.event.ActionEvent.class).invoke(ui, new Object[] {null}));
    }

    /** Puts the train on the platform and makes its timetable one journey to the far station, accessories set the other way. */
    private static List<Edge> timetableFromThePlatform() throws Exception
    {
        final Layout railway = railway();

        assertTrue(railway.isSimulate(), "precondition: the frozen railway's configuration does not simulate");

        railway.setMinDelay(0);
        railway.setMaxDelay(0);

        assertTrue(railway.moveLocomotive(TRAIN, PLATFORM, false), "precondition: the train could not be put on "
            + PLATFORM);

        final List<Edge> way = railway.bfs(railway.getPoint(PLATFORM), railway.getPoint(DESTINATION), null);

        assertTrue(way != null && !way.isEmpty(), "precondition: no way from " + PLATFORM + " to " + DESTINATION);

        final Map<String, Accessory.accessorySetting> settings = settingsAlong(way);

        assertTrue(!settings.isEmpty(), "precondition: nothing on the way from " + PLATFORM + " to " + DESTINATION
            + " is set by the path, so there is nothing to see");

        for (Map.Entry<String, Accessory.accessorySetting> c : settings.entrySet())
        {
            model.getAccessoryByName(c.getKey()).setSwitched(!Accessory.isThrow(c.getValue()));
        }

        final TimetablePath entry = new TimetablePath(model.getLocByName(TRAIN), way, 0);

        railway.setTimetable(new ArrayList<>(Arrays.asList(entry)));

        return way;
    }

    /** The same, and presses Execute Timetable, and waits for the run to end. */
    private static List<Edge> runFromThePlatform() throws Exception
    {
        final List<Edge> way = timetableFromThePlatform();

        final Layout railway = railway();

        final TimetablePath entry = railway.getTimetable().get(0);

        powerOn();

        final AbstractButton execute = executeButton();

        try (Answering answering = yesToTheArmedRoutes())
        {
            Components.select(execute);

            Components.press(execute);

            assertTrue(Components.waitFor(entry::isExecuted, 60000), "the timetable's entry did not run: "
                + answering.asked());

            assertTrue(Components.waitFor(() -> railway.getActiveLocomotives().isEmpty()
                && Components.onTheEventThread(execute::isEnabled), 60000), "the timetable did not finish");
        }

        return way;
    }

    /** What the path sets, accessory by accessory, in path order. */
    private static Map<String, Accessory.accessorySetting> settingsAlong(List<Edge> path)
    {
        Map<String, Accessory.accessorySetting> settings = new java.util.LinkedHashMap<>();

        for (Edge e : path) settings.putAll(e.getConfigCommands());

        return settings;
    }

    // ---------------------------------------------------------------- the fixture

    /** Yes to the warning about armed conditional routes, which the snapshot's routes may raise; OK to the rest. */
    private static Answering yesToTheArmedRoutes()
    {
        return Answering.start(message -> message.equals(I18n.t("route.ui.confirmConditionalRoutesActiveProceed"))
            ? Answering.press(I18n.t("ui.yes")) : Answering.pressAt(0));
    }

    private static void powerOn() throws Exception
    {
        if (!model.getPowerState()) model.go();

        assertTrue(model.waitForPowerState(true, PATIENCE_MS), "precondition: the power is not on");
    }

    private static Layout railway()
    {
        return model.getAutoLayout();
    }

    /**
     * Gives the railway a timetable of two journeys of this class's train and waits for the tab to show them; the tab's
     * redraw is asked for directly, as setup.
     */
    private static List<TimetablePath> twoEntries(boolean run) throws Exception
    {
        List<Edge> edges = new ArrayList<>(railway().getEdges());

        assertTrue(edges.size() >= 2, "precondition: the railway has no edges to make a timetable from");

        List<TimetablePath> entries = new ArrayList<>();

        for (int i = 0; i < 2; i++)
        {
            TimetablePath entry = new TimetablePath(model.getLocByName(TRAIN), Arrays.asList(edges.get(i)),
                run ? System.currentTimeMillis() - 60000 + i : 0);

            entry.setSecondsToNext(3000 * (i + 1));

            entries.add(entry);
        }

        railway().setTimetable(entries);

        Reflect.method(org.traincontrol.gui.autonomy.TimetableTab.class, "repaintTimetable").invoke(ui.timetableTab());

        assertTrue(Components.waitFor(() -> rows() == 2, PATIENCE_MS), "precondition: the tab shows " + rows()
            + " rows, not the two entries");

        return entries;
    }

    private static JTable timetableTable()
    {
        try
        {
            return (JTable) Reflect.get(TrainControlUI.class, ui, "timetable");
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    private static int rows()
    {
        return Components.onTheEventThread(() -> timetableTable().getRowCount());
    }

    /** Right-clicks a row of the timetable, with its tab in front, and gives back the menu that opened. */
    private static JPopupMenu onRow(int row) throws Exception
    {
        final JTable table = timetableTable();

        Components.select(table);

        Components.settle();

        final java.awt.Rectangle cell = Components.onTheEventThread(() -> table.getCellRect(row, 1, true));

        SwingUtilities.invokeLater(() -> table.dispatchEvent(new java.awt.event.MouseEvent(table,
            java.awt.event.MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, cell.x + 4, (int) cell.getCenterY(),
            1, true, java.awt.event.MouseEvent.BUTTON3)));

        assertTrue(Components.waitFor(() -> Components.popupShowing() != null, PATIENCE_MS), "a right-click on row " + row
            + " of the timetable opened no menu");

        return Components.popupShowing();
    }

    /**
     * Chooses the item of a menu that says this, as a click does: the menu closes first, so its question never opens
     * under the menu still showing (flakes.tsv row 17).
     */
    private static void press(JPopupMenu menu, String key)
    {
        JMenuItem item = Components.itemNamed(menu, I18n.t(key));

        assertNotNull(item, "the timetable's menu has no " + I18n.t(key));

        Mouse.choose(item);
    }

    /**
     * Presses the item on a row and answers the question No; `nothingAsked` is the failure if none comes.  Waits out
     * what a Yes would have started, which runs on a worker.
     */
    private static void pressAnsweredNo(int row, String key, String nothingAsked) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.no"))))
        {
            press(onRow(row), key);

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), nothingAsked);

            Thread.sleep(1000);

            Components.settle();
        }
    }

    /** The Auto tab's Execute Timetable button, by its field, and saying what the operator reads on it. */
    private static AbstractButton executeButton() throws Exception
    {
        AbstractButton execute = (AbstractButton) Reflect.get(TrainControlUI.class, ui, "executeTimetable");

        assertEquals(Components.onTheEventThread(execute::getText), I18n.t("ui.main.executeTimetable"),
            "the window's Execute Timetable does not say so");

        return execute;
    }

    /** How many timetable entries the active configuration in the layout's folder holds, read from the file. */
    private static int savedEntries()
    {
        try
        {
            String active = ui.getActiveDiagramConfiguration();

            File file = new File(sandbox.getFolder(), "config/autonomy/configuration-" + active + ".json");

            org.json.JSONObject configuration = new org.json.JSONObject(new String(
                java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8));

            org.json.JSONObject globals = configuration.optJSONObject("globals");

            org.json.JSONArray timetable = globals == null ? null : globals.optJSONArray("timetable");

            return timetable == null ? 0 : timetable.length();
        }
        catch (java.io.IOException e)
        {
            throw new IllegalStateException(e);
        }
    }
}
