package regression;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Layout.PathPreference;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.LogPanel;
import org.traincontrol.gui.autonomy.AutonomySettingsTab;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Components;
import support.Diagrams;
import support.DiskState;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.ProgramConstants;
import support.Questions;
import support.Reflect;
import support.SandboxedWindow;
import support.Settle;
import support.TestStation;

/**
 * A routing rule chosen before 3.0.0 has to reach the configuration, or wait until it can.  It was a java Preference
 * pushed into a static on Layout and is now a per-configuration setting; with no configuration to carry it into the old
 * key must survive, or RANDOM takes its place silently, for ever.
 *
 * The success path deletes the key only once persistPathPreference answers true.  The branch above it once looked at
 * the LIVE layout, which carries what this method wrote on the previous call, so the second call deleted the key (the
 * migration runs from loadAutoLayoutSettings, which has fourteen callers).
 */
public class testTheRoutingChoiceSurvivesTheUpgrade
{
    /** What TrainControlUI's preference node was before this class swapped it out. */
    private static Preferences realPrefs;

    /** The throwaway node the tests read and write instead. */
    private static Preferences ourPrefs;

    /**
     * Gives this class its own preference node, so nothing it writes can reach the operator: a TrainControl started
     * DURING a battery run read the key from TrainControlUI's node and stored it into the operator's live
     * configuration.  So the field is swapped, not the value: `Preference.NODE` is private static final, so it is
     * written through Reflect.setStatic; if that stops working this asserts rather than falling back (a guard that
     * silently stops guarding is worse).
     */
    @BeforeClass
    public void useOurOwnPreferences() throws Exception
    {
        realPrefs = (Preferences) ProgramConstants.get(Preference.class, "NODE");

        ourPrefs = Preferences.userRoot()
            .node("org/traincontrol/test/routingChoice");

        Reflect.setStatic(Preference.class, "NODE", ourPrefs);

        assertSame(TrainControlUI.getPrefs(), ourPrefs,
            "the preference node could not be swapped, so this class would write the operator's own "
            + "settings - which is how a battery once changed his routing rule underneath him "
            + "(RC-A12).  Reflect.setStatic no longer reaches a static final and this needs "
            + "another way in");
    }

    /** Puts the real node back, and takes the throwaway one away with it. */
    @AfterClass(alwaysRun = true)
    public void giveThePreferencesBack() throws Exception
    {
        if (realPrefs != null) Reflect.setStatic(Preference.class, "NODE", realPrefs);

        // Emptied, not removed: compiled code may still read the swapped-in node as a constant (the field is final) and
        // a window's queued events read it after this method, so removing it made them throw "Node has been removed" on
        // the event thread, after the last test, where no test could take the fault (OB-552)
        if (ourPrefs != null) ourPrefs.clear();
    }

    /** The key as it was spelled before the setting moved - written out, as the migration writes it. */
    private static final String LEGACY = "AutonomyPathPreference";

    /**
     * A refused routing change puts the dropdown back, without asking twice: choosing a rule while trains run is
     * refused, and the dropdown kept the rule picked (its siblings timetableCapture and toggleSpecifiedRoutes restore
     * themselves).  Asserted: the control ends up on the rule the layout uses, and does not re-enter the listener,
     * measured by a DEADLINE (`setSelectedIndex` fires an ActionEvent, so an unguarded restore opens a modal dialog
     * that never returns).
     */
    @Test
    public void testARefusedRoutingChangePutsTheDropdownBack() throws Exception
    {
        onAWindow("the dropdown lives on a window", null, (ui, model) ->
        {
            // The rule the railway is actually following; getAutoLayout builds one if there is none.
            model.getAutoLayout().setPathPreference(PathPreference.LONGEST_LENGTH);

            // Busy, without a train moving: isAutonomyBusy() answers true on this flag alone.
            Reflect.setRun(ui, "stagingFlowActive", true);

            final JComboBox<?> dropdown = dropdownOf(ui);

            assertNotNull(dropdown, "the dropdown was never mounted, so this test proves nothing");

            // What a user's refused choice leaves behind: a control showing something else.
            showTheFirstRuleUnchosen(ui);

            assertEquals(dropdown.getSelectedIndex(), 0, "precondition: the control is on the wrong rule");

            final CountDownLatch done = new CountDownLatch(1);

            SwingUtilities.invokeLater(() ->
            {
                restoreTheDropdown(ui);
                done.countDown();
            });

            assertTrue(done.await(20, TimeUnit.SECONDS),
                "restoring the dropdown never returned.  setSelectedIndex fires an ActionEvent, so an "
                + "unguarded restore re-enters the listener, finds the railway still busy and opens a "
                + "modal dialog on the event thread - which is the second dialog a user would have had "
                + "to dismiss, and here is a hang.  That is what the TODO meant by safely (RC-B11)");

            assertEquals(dropdown.getSelectedIndex(), placeOf(PathPreference.LONGEST_LENGTH),
                "the dropdown does not show the rule the layout is actually using, so the one control "
                + "that reports the routing rule is reporting one that is not in force (RC-B11)");

            assertEquals(model.getAutoLayout().getPathPreference(), PathPreference.LONGEST_LENGTH,
                "restoring the control changed the railway's rule, so the restore is writing through "
                + "the listener instead of being ignored by it");
        });
    }

    /** The order the dropdown speaks, read from the window rather than copied. */
    private static PathPreference[] routingOrder()
    {
        return (PathPreference[]) ProgramConstants.get(AutonomySettingsTab.class, "ROUTING_ORDER");
    }

    private static int placeOf(PathPreference rule)
    {
        return Arrays.asList(routingOrder()).indexOf(rule);
    }

    /** Whether the control's tooltip explains this rule. */
    private static boolean explains(JComboBox<?> dropdown, PathPreference rule)
    {
        return dropdown.getToolTipText().contains(I18n.t("autolayout.ui.tooltip.pathPreference" + rule.name()));
    }

    /** What the log says of a rule the setup did not keep. */
    private static String notStored(PathPreference rule)
    {
        return I18n.f("autolayout.warnRoutingRuleNotStored", I18n.t("autolayout.ui.pathPreference" + rule.name()));
    }

    /** Puts the dropdown back on the rule in force, as a refused pick does; event thread only. */
    private static void restoreTheDropdown(TrainControlUI ui)
    {
        MainWindow.call(ui, "restoreRoutingLogicSelection");
    }

    /** Whether a selection on the dropdown is the program's own, not a choice. */
    private static boolean isRestoring(TrainControlUI ui)
    {
        return Components.onTheEventThread(() -> (Boolean) Reflect.get(AutonomySettingsTab.class, ui.autonomySettingsTab(),
            "restoringRoutingLogic"));
    }

    /** Has the control show the first rule with the layout's rule unchanged, as a refused pick would leave it. */
    private static void showTheFirstRuleUnchosen(TrainControlUI ui)
    {
        Components.run(() ->
        {
            Reflect.set(AutonomySettingsTab.class, ui.autonomySettingsTab(), "restoringRoutingLogic", true);
            dropdownOf(ui).setSelectedIndex(0);
            Reflect.set(AutonomySettingsTab.class, ui.autonomySettingsTab(), "restoringRoutingLogic", false);
        });
    }

    /**
     * With nowhere to store it, the choice stays on disk however many times the migration runs.  Each tick of an
     * autonomy settings checkbox calls loadAutoLayoutSettings, which calls the migration.  The session is left null,
     * the state of every user whose autonomy comes from the JSON file, and of every diagram user just after a diagram
     * edit has reset the session.
     */
    @Test
    public void testTheOldChoiceIsKeptUntilSomethingCanStoreIt() throws Exception
    {
        onAWindow("the migration lives on a window", "SHORTEST_LENGTH", (ui, model) ->
        {
            // No session, so there is nowhere to put the answer.
            giveTheWindowThisSession(ui, null);

            Layout live = new Layout(model);

            migrateTheStoredChoice(ui, live);

            assertEquals(storedChoice(), "SHORTEST_LENGTH",
                "the first migration deleted the only durable copy of the choice even though it had "
                + "nothing to store it in - LE-B5's own fix, which is to keep the key until "
                + "persistPathPreference says it landed");

            assertEquals(live.getPathPreference(),
                PathPreference.SHORTEST_LENGTH,
                "the choice did not reach the running layout, so this session routes at random even "
                + "though the user's answer is sitting on disk");

            // The tick of a checkbox: nothing about the world has changed, so nothing about the answer should.
            migrateTheStoredChoice(ui, live);

            assertEquals(storedChoice(), "SHORTEST_LENGTH",
                "the SECOND migration deleted the key, because it asked the live layout whether the "
                + "configuration had answered - and the live layout was carrying what the FIRST call "
                + "had just written into it in memory.  Nothing was ever stored, so the user's choice "
                + "is gone and every future session routes at random (RC-A2)");
        });
    }

    /**
     * A configuration that exists and has NOT answered gets the old choice written into it: a session with an active
     * configuration carrying no pathPreference, the migration working end to end.
     *
     * MUTATION THIS CATCHES: in `AutonomySettingsTab`'s migration, take any stored configuration as having answered (drop
     * `stored.getGlobal("pathPreference") != null`): the legacy key is deleted and nothing is ever stored.
     */
    @Test
    public void testAConfigurationWithNoAnswerIsGivenTheOldOne() throws Exception
    {
        onAWindow("the migration lives on a window", "SHORTEST_LENGTH", (ui, model) ->
        {
            AutonomySession session =
                aSessionWithRoom(Files.createTempDirectory("tc-routing-blank").toFile());

            assertNull(session.fold().getGlobal("pathPreference"),
                "the fixture already carries an answer, so this test would prove nothing");

            giveTheWindowThisSession(ui, session);

            Layout live = new Layout(model);

            migrateTheStoredChoice(ui, live);

            assertEquals(session.fold().getGlobal("pathPreference"), "SHORTEST_LENGTH",
                "the choice was not written into the configuration that had room for it - which is "
                + "the migration doing its job, and the only test that watches it happen");

            assertNull(storedChoice(),
                "the old key survived a migration that succeeded, so it will be offered again next "
                + "start and can overrule a choice made since");
        });
    }

    /**
     * A rule already in the loaded layout is not overruled by the pre-upgrade one.  For autonomy from autonomy.json
     * there is no active configuration, so getGlobal can never answer, but Layout.fromJSON DOES read pathPreference;
     * a check asking only the store pushed the pre-upgrade key over it on every settings refresh.
     */
    @Test
    public void testARuleAlreadyInTheLayoutIsNotOverruled() throws Exception
    {
        onAWindow("the migration lives on a window", "SHORTEST_LENGTH", (ui, model) ->
        {
            // No session at all, which is the legacy user exactly.
            giveTheWindowThisSession(ui, null);

            Layout live = new Layout(model);

            // Their own answer, as Layout.fromJSON would have left it.
            live.setPathPreference(
                PathPreference.LEAST_RECENTLY_VISITED);

            migrateTheStoredChoice(ui, live);

            assertEquals(live.getPathPreference(),
                PathPreference.LEAST_RECENTLY_VISITED,
                "the pre-upgrade preference was pushed over the rule the loaded configuration already "
                + "carried.  For a user whose autonomy comes from autonomy.json there is no store to "
                + "ask, so this happens on every settings refresh and their own file never wins "
                + "(RC-A8)");

            assertNull(storedChoice(),
                "the loaded layout has its own answer, so the pre-upgrade key is stale and must go - "
                + "kept, it comes back and overrules them at the next start");
        });
    }

    /**
     * Once the configuration holds an answer, the old key goes and does not come back: a key kept for ever would
     * overrule a choice made from the dropdown after upgrading.  Both directions in one class because satisfying
     * either alone is trivial and wrong.
     */
    @Test
    public void testTheOldChoiceGoesOnceTheConfigurationHasOne() throws Exception
    {
        onAWindow("the migration lives on a window", "SHORTEST_LENGTH", (ui, model) ->
        {
            AutonomySession session =
                aSessionWithRoom(Files.createTempDirectory("tc-routing-choice").toFile());

            // The user's answer, already in the configuration, whether by an earlier migration or by the dropdown.
            assertTrue(session.fold().setGlobal("pathPreference", "LONGEST_LENGTH"),
                "the fixture could not store a global, so this test would pass for the wrong reason");

            giveTheWindowThisSession(ui, session);

            Layout live = new Layout(model);

            migrateTheStoredChoice(ui, live);

            assertNull(storedChoice(),
                "the pre-upgrade key survived even though the configuration has its own answer - so a "
                + "choice the user makes from the dropdown is overruled by the old one at every start "
                + "(RC-A2)");

            assertEquals(session.fold().getGlobal("pathPreference"), "LONGEST_LENGTH",
                "the migration overwrote the configuration's own answer with the pre-upgrade one");
        });
    }

    /**
     * The Auto tab on a layout whose autonomy is an `autonomy.json` stays SHUT (MT-244): nothing at start-up parses or
     * activates `autonomy.json` any more (OB-254), so the tab would stand in front of an empty model.
     */
    @Test
    public void testTheAutoTabStaysShutWithALegacyAutonomyJson() throws Exception
    {
        Display.needed("the tab is on a window");

        final SandboxedWindow window = new SandboxedWindow();

        try
        {
            final LayoutSandbox sandbox = window.hold(LayoutSandbox.open());

            // THE LEGACY STATE, which the fixture is not: it ships a diagram configuration called Main, which asking
            // for a session makes active.  An upgrading user has NO diagram configuration and an autonomy.json beside
            // it.
            File diagramSetups = new File(sandbox.getFolder(), "config/autonomy");

            if (diagramSetups.isDirectory())
            {
                for (File f : diagramSetups.listFiles()) f.delete();

                diagramSetups.delete();
            }

            assertFalse(diagramSetups.exists(),
                "the sandbox still has a diagram setup folder, so this is not the legacy state");

            final MarklinControlStation model = TestStation.simulated();

            model.stop();

            final TrainControlUI ui = window.openWindow(model);

            // The legacy path: a graph parsed straight from an autonomy.json, with no diagram configuration behind it.
            model.parseAuto(DiskState.text(new File("test/operator_layout/config/autonomy_legacy/autonomy.json")));

            assertTrue(model.hasAutoLayout() && model.getAutoLayout().isValid(),
                "precondition: the legacy file must parse, or the tab is off for a reason that has "
                + "nothing to do with this finding.  " + Layout.getLastError());

            assertNull(Reflect.getRun(ui, "activeDiagramConfiguration"),
                "precondition: this test is about a layout with NO diagram configuration active");

            Components.run(() -> MainWindow.call(ui, "refreshAutonomyTabState"));

            final JTabbedPane pane = MainWindow.part(ui, "KeyboardTab");

            assertTrue(pane.getTabCount() > 2, "the window has no Auto tab to ask about");

            // Before a session exists the tab's state is whatever start-up left; the claim is about the state AFTER
            // one.
            boolean beforeASession = pane.isEnabledAt(2);

            // AND WITH A SESSION IN EXISTENCE: `loaded` is `session == null || activeDiagramConfiguration != null`, so
            // the tab is only at risk once something has built a session; asking for it makes this test discriminate.
            assertNotNull(ui.getAutonomySession(),
                "asking for a session on a local layout did not produce one, so the state this "
                + "finding is about cannot be reached from here and the assertion below proves "
                + "nothing");

            assertNull(Reflect.getRun(ui, "activeDiagramConfiguration"),
                "building a session set an active diagram configuration, so this is no longer the "
                + "legacy state");

            Components.run(() -> MainWindow.call(ui, "refreshAutonomyTabState"));

            assertFalse(pane.isEnabledAt(2),
                "the Auto tab is OPEN on a layout whose autonomy is an autonomy.json and which has no"
                + " diagram configuration. Adam, 2026-09-13: \"The tab should stay shut until they"
                + " import.\" Nothing at start-up activates that file any more, so the tab is not"
                + " holding a running railway for this user - it is offering a way into the old model"
                + " instead of the import. (It was "
                + (beforeASession ? "open" : "shut") + " before a session existed.)");
        }
        finally
        {
            window.close();
        }
    }

    /** Sets the window's autonomy session field, which is null for a user whose autonomy comes from autonomy.json. */
    private static void giveTheWindowThisSession(TrainControlUI ui, Object session)
        throws Exception
    {
        Reflect.setRun(ui, "autonomySession", session);
    }

    /** Runs the window's start-up migration of the stored path preference onto `live`. */
    private static void migrateTheStoredChoice(TrainControlUI ui, Layout live)
    {
        MainWindow.call(ui, "migrateStoredPathPreference", live);
    }

    /** What a claim does with a window, a simulated station and a sandboxed layout. */
    private interface Body
    {
        void run(TrainControlUI ui, MarklinControlStation model) throws Exception;
    }

    /** Runs `body` on a fresh window with no legacy key, once the window has loaded its settings. */
    private static void inAWindow(Body body) throws Exception
    {
        onAWindow("the routing dropdown lives on a window", null, (ui, model) ->
        {
            // The station was started with no view; the log reaches the window only through this.
            Reflect.set(MarklinControlStation.class, model, "view", ui);

            // The window loads its settings after setViewListener; wait for that load (bounded) so it cannot undo a claim.
            Settle.until(() -> model.hasAutoLayout(), 10000);

            model.getAutoLayout();

            Components.drain(4);

            body.run(ui, model);
        });
    }

    /** The pre-upgrade choice as stored now, or null. */
    private static String storedChoice()
    {
        return TrainControlUI.getPrefs().get(LEGACY, null);
    }

    /**
     * Runs `body` on a fresh window over a sandbox, with the legacy key stored as `legacy` (null: none); the key is put
     * back and everything is closed after.
     */
    private static void onAWindow(String why, String legacy, Body body) throws Exception
    {
        Display.needed(why);

        // The window's node, which is the throwaway this class installed.
        Preferences prefs = TrainControlUI.getPrefs();

        String was = prefs.get(LEGACY, null);

        final SandboxedWindow window = new SandboxedWindow();

        try
        {
            if (legacy == null) prefs.remove(LEGACY); else prefs.put(LEGACY, legacy);

            // Before the model, not just before the window (OB-111).
            window.hold(LayoutSandbox.open());

            final MarklinControlStation model = TestStation.simulatedInDebug();

            body.run(window.openWindow(model), model);
        }
        finally
        {
            if (was == null) prefs.remove(LEGACY); else prefs.put(LEGACY, was);

            window.close();
        }
    }

    /** A setup with one configuration, so it has room for the answer. */
    private static AutonomySession aSessionWithRoom() throws Exception
    {
        return aSessionWithRoom(Files.createTempDirectory("tc-routing-room").toFile());
    }

    private static AutonomySession aSessionWithRoom(File folder) throws Exception
    {
        AutonomySession session = new AutonomySession(folder);

        LayoutDiagram page = new LayoutDiagram("Routing Page", 8, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);

        page.setEdit(true);
        page.checkBounds();

        session.open(Arrays.asList(page));
        session.initialize("Default");

        return session;
    }

    private static JComboBox<?> dropdownOf(TrainControlUI ui)
    {
        return MainWindow.part(ui, "algorithmType");
    }

    /** What the window's log shows, after what is queued has run. */
    private static String logOf(TrainControlUI ui) throws Exception
    {
        settle();

        return MainWindow.<LogPanel>part(ui, "logView").text();
    }

    /** Lets the event thread finish what is queued, twice: the dropdown's listener queues its work. */
    private static void settle() throws Exception
    {
        Components.drain(2);
    }

    /** Picks `rule` in the dropdown as a person would. */
    private static void pick(TrainControlUI ui, PathPreference rule) throws Exception
    {
        Components.run(() -> dropdownOf(ui).setSelectedIndex(placeOf(rule)));

        settle();
    }

    /**
     * Picks a rule other than this one while a run holds the setup, which must be refused, and closes the refusal; the
     * dropdown has been put back behind it by then.
     */
    private static void pickRefused(TrainControlUI ui, int inForceAt) throws Exception
    {
        // Posted: the refusal is a modal question that holds the event thread until it is closed.
        SwingUtilities.invokeLater(() -> dropdownOf(ui).setSelectedIndex(inForceAt == 0 ? 1 : 0));

        assertTrue(Questions.awaitPane(null, 10000) != null, "the refused pick was not said");

        Questions.closeAll();
    }

    /** A chosen rule is written to the layout and the setup, explained on the control, and not said to have failed. */
    @Test
    public void testAChosenRuleIsKeptShownAndExplained() throws Exception
    {
        inAWindow((ui, model) ->
        {
            PathPreference rule = PathPreference.FEWEST_POINTS;

            AutonomySession session = aSessionWithRoom();

            giveTheWindowThisSession(ui, session);

            model.getAutoLayout().setPathPreference(PathPreference.RANDOM);

            pick(ui, rule);

            assertEquals(model.getAutoLayout().getPathPreference(), rule, "the chosen rule is not the layout's");
            assertEquals(session.fold().getGlobal("pathPreference"), rule.name(), "the chosen rule did not reach the setup");

            assertTrue(explains(dropdownOf(ui), rule),
                "the control does not explain the rule just chosen");

            assertFalse(logOf(ui).contains(notStored(rule)),
                "a rule that was stored was reported as not stored");

            // A pick equal to the layout's rule writes nothing, and no pick at all changes nothing.
            PathPreference inForce =
                PathPreference.LONGEST_LENGTH;

            model.getAutoLayout().setPathPreference(inForce);

            session.fold().setGlobal("pathPreference", "MOST_POINTS");

            pick(ui, inForce);

            assertEquals(session.fold().getGlobal("pathPreference"), "MOST_POINTS", "choosing the rule in force wrote the setup");

            final JComboBox<?> none = dropdownOf(ui);

            Components.run(() -> none.setSelectedIndex(-1));

            settle();

            assertEquals(model.getAutoLayout().getPathPreference(), inForce, "choosing nothing changed the rule");
        });
    }

    /** A rule the setup cannot keep is said aloud, and still used. */
    @Test
    public void testARuleThatCannotBeStoredIsSaidAloud() throws Exception
    {
        inAWindow((ui, model) ->
        {
            PathPreference rule = PathPreference.MOST_STATIONS;

            // Opened with no configuration: setGlobal has nowhere to write and says so.
            AutonomySession bare = new AutonomySession(
                Files.createTempDirectory("tc-routing-bare").toFile());

            giveTheWindowThisSession(ui, bare);

            model.getAutoLayout().setPathPreference(PathPreference.RANDOM);

            pick(ui, rule);

            assertEquals(model.getAutoLayout().getPathPreference(), rule, "the rule was not used");

            assertTrue(logOf(ui).contains(notStored(rule)),
                "a rule that could not be kept was not said to be");
        });
    }

    /** A pick with no setup yet builds it for the layout (a person clicked); a refresh never does. */
    @Test
    public void testAPickBuildsTheSetupButARefreshDoesNot() throws Exception
    {
        inAWindow((ui, model) ->
        {
            Preferences prefs = TrainControlUI.getPrefs();

            prefs.put(LEGACY, "SHORTEST_LENGTH");

            giveTheWindowThisSession(ui, null);

            migrateTheStoredChoice(ui, new Layout(model));

            assertNull(ui.autonomySession(),
                "a settings refresh built the setup");

            model.getAutoLayout().setPathPreference(PathPreference.RANDOM);

            pick(ui, PathPreference.MOST_POINTS);

            assertNotNull(ui.autonomySession(),
                "a person's pick did not build the setup that keeps the rule");
        });
    }

    /** Putting the dropdown back holds the flag while the selection event is delivered, shows the rule, and explains it. */
    @Test
    public void testRestoringTheDropdownHoldsTheFlagAndExplainsTheRule() throws Exception
    {
        inAWindow((ui, model) ->
        {
            PathPreference rule = PathPreference.LONGEST_LENGTH;

            model.getAutoLayout().setPathPreference(rule);

            final JComboBox<?> dropdown = dropdownOf(ui);

            showTheFirstRuleUnchosen(ui);

            final List<Object> flagSeen = new ArrayList<>();

            dropdown.addActionListener(e -> flagSeen.add(isRestoring(ui)));

            Components.run(() -> restoreTheDropdown(ui));

            assertEquals(flagSeen, Arrays.asList(true), "the selection event was not delivered under the flag");
            assertEquals(isRestoring(ui), false, "the flag was left held");
            assertEquals(dropdown.getSelectedIndex(), placeOf(rule));

            assertTrue(explains(dropdown, rule),
                "the restored control does not explain the rule shown");
        });
    }

    /** Nothing to carry: no layout, a stored choice this build does not have, or no stored choice. */
    @Test
    public void testNothingToCarryLeavesEverythingAlone() throws Exception
    {
        inAWindow((ui, model) ->
        {
            Preferences prefs = TrainControlUI.getPrefs();

            giveTheWindowThisSession(ui, aSessionWithRoom());

            Layout live = new Layout(model);

            // No loaded layout: nothing to carry it onto, and the key is kept.
            prefs.put(LEGACY, "SHORTEST_LENGTH");

            migrateTheStoredChoice(ui, null);

            assertEquals(prefs.get(LEGACY, null), "SHORTEST_LENGTH", "a migration with no layout deleted the key");

            // A choice this build does not have: kept so it can be retried, the layout unchanged.
            prefs.put(LEGACY, "NO_SUCH_RULE");

            migrateTheStoredChoice(ui, live);

            assertEquals(prefs.get(LEGACY, null), "NO_SUCH_RULE", "an unknown stored choice was deleted");
            assertEquals(live.getPathPreference(), PathPreference.RANDOM);

            // Nothing stored: nothing changes and nothing is reported.
            prefs.remove(LEGACY);

            String before = logOf(ui);

            migrateTheStoredChoice(ui, live);

            assertEquals(logOf(ui), before, "a migration with nothing stored reported something");
            assertEquals(live.getPathPreference(), PathPreference.RANDOM);
        });
    }

    /** A pick refused because a run holds the setup is put back before the refusal is said, and changes nothing. */
    @Test
    public void testARefusedPickIsPutBackBeforeItIsSaid() throws Exception
    {
        inAWindow((ui, model) ->
        {
            PathPreference inForce = PathPreference.LONGEST_LENGTH;

            model.getAutoLayout().setPathPreference(inForce);

            giveTheWindowThisSession(ui, aSessionWithRoom());

            final JComboBox<?> dropdown = dropdownOf(ui);

            final int inForceAt = placeOf(inForce);

            Components.run(() -> dropdown.setSelectedIndex(inForceAt));

            settle();

            Reflect.setRun(ui, "stagingFlowActive", true);

            pickRefused(ui, inForceAt);

            assertEquals(dropdown.getSelectedIndex(), inForceAt, "a refused pick was left showing on the control");
            assertEquals(model.getAutoLayout().getPathPreference(), inForce, "a refused pick changed the rule");
        });
    }

    /** A pick whose layout is gone by the time it is handled does nothing, and does not build another. */
    @Test
    public void testAPickWhoseLayoutIsGoneDoesNothing() throws Exception
    {
        inAWindow((ui, model) ->
        {
            final JComboBox<?> dropdown = dropdownOf(ui);

            Components.run(() ->
            {
                dropdown.setSelectedIndex(4);
                model.clearAutoLayout();
            });

            settle();

            assertFalse(model.hasAutoLayout(), "a pick handled after the layout went built a layout");
        });
    }

    /** A rule whose setup cannot be written to is said aloud, whatever the cause. */
    @Test
    public void testARuleTheSetupFailsToWriteIsSaidAloud() throws Exception
    {
        inAWindow((ui, model) ->
        {
            PathPreference rule = PathPreference.MOST_POINTS;

            File folder = Files.createTempDirectory("tc-routing-gone").toFile();

            giveTheWindowThisSession(ui, aSessionWithRoom(folder));

            model.getAutoLayout().setPathPreference(PathPreference.RANDOM);

            // The folder the setup saves into goes away: the save throws.

            Files.walk(folder.toPath()).sorted(java.util.Comparator.reverseOrder())
                .forEach(p -> p.toFile().delete());

            folder.createNewFile();

            pick(ui, rule);

            assertTrue(logOf(ui).contains(notStored(rule)),
                "a rule whose save threw was not said to be unkept");
        });
    }

    /** The dropdown and its label are built from the designer's controls: one item per rule, in the language, capped. */
    @Test
    public void testTheDropdownIsMountedFromTheDesigner() throws Exception
    {
        inAWindow((ui, model) ->
        {
            JComboBox<?> dropdown = dropdownOf(ui);

            PathPreference[] order = routingOrder();

            assertEquals(dropdown.getItemCount(), order.length, "the designer's own items were kept, or a rule is missing");

            for (int at = 0; at < order.length; at++)
            {
                assertEquals(dropdown.getItemAt(at),
                    I18n.t("autolayout.ui.pathPreference" + order[at].name()), "item " + at);
            }

            JLabel label = MainWindow.part(ui, "jLabel2");

            assertEquals(label.getText(), I18n.t("ui.main.routingLogic"), "the label is not in the language");
            assertEquals(label.getToolTipText(), I18n.t("ui.main.tooltip.routingLogic"));

            assertEquals(dropdown.getPreferredSize().width, 230, "the dropdown's preferred width is not the capped one");
            assertEquals(dropdown.getMaximumSize().width, 230, "the dropdown's maximum width is not the capped one");

            assertTrue(explains(dropdown, order[dropdown.getSelectedIndex()]),
                "the dropdown starts with no explanation of the rule it shows");
        });
    }

    /**
     * A window explains the rule it starts on as soon as it is built, before any layout is loaded.
     *
     * The model is null at that point and the restore returns early until an Auto layout exists, so the mount's own
     * refresh is the only thing that gives the dropdown its rule text then.
     *
     * MUTATION this catches: removing the `refreshRoutingLogicTooltip()` call from `AutonomySettingsTab.mountRoutingLogic`.
     */
    @Test
    public void testTheDropdownExplainsItsRuleOnceBuilt() throws Exception
    {
        Display.needed("the routing dropdown lives on a window");

        final TrainControlUI ui = SandboxedWindow.build();

        try
        {
            final JComboBox<?> dropdown = dropdownOf(ui);

            assertEquals(dropdown.getSelectedIndex(), 0, "the window does not start on the first rule");

            assertTrue(explains(dropdown, routingOrder()[0]), "a window just built does not explain the rule it shows");
        }
        finally
        {
            Components.run(() -> ui.dispose());
        }
    }

    /**
     * A refused pick puts the Auto route list back to the routes the layout activates, not only the dropdown.
     *
     * The list's selection can drift from the layout by keyboard (arrow keys, Ctrl-A fire no mouse release), and the
     * refusal is the one place that is put right again.
     *
     * MUTATION this catches: dropping `this.ui.applyAutoRouteListSelections()` from the putBack in `AutonomySettingsTab.mountRoutingLogic`.
     */
    @Test
    public void testARefusedPickPutsTheRouteListBack() throws Exception
    {
        inAWindow((ui, model) ->
        {
            for (int id : new int[] { 9831, 9832 })
            {
                model.newRoute("RL route " + id, id,
                    Collections.singletonList(RouteCommand.RouteCommandStop()),
                    8800 + id % 10, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);
            }

            final int a = model.getRoute("RL route 9831").getId();
            final int b = model.getRoute("RL route 9832").getId();

            model.getAutoLayout().setActivateRouteIDs(Collections.singletonList(a));

            Components.run(() -> ui.updateAutoRouteList());

            final JList<?> list = MainWindow.part(ui, "autoRouteList");

            final int atA = indexOfRoute(list, a);
            final int atB = indexOfRoute(list, b);

            assertTrue(atA >= 0 && atB >= 0 && atA != atB, "the route list does not hold both routes");

            giveTheWindowThisSession(ui, aSessionWithRoom());

            final JComboBox<?> dropdown = dropdownOf(ui);

            final int inForceAt = dropdown.getSelectedIndex();

            Reflect.setRun(ui, "stagingFlowActive", true);

            // The selection drifts to B with no event the layout hears.
            Components.run(() -> list.setSelectedIndex(atB));

            assertEquals(list.getSelectedIndices(), new int[] { atB }, "the drift was not set up");

            pickRefused(ui, inForceAt);

            assertEquals(list.getSelectedIndices(), new int[] { atA }, "a refused pick left the route list off the layout's routes");
            assertEquals(model.getAutoLayout().getActivateRouteIDs(), Collections.singletonList(a));
        });
    }

    private static int indexOfRoute(JList<?> list, int id)
    {
        for (int i = 0; i < list.getModel().getSize(); i++)
        {
            if (((MarklinRoute) list.getModel().getElementAt(i)).getId() == id) return i;
        }

        return -1;
    }
}
