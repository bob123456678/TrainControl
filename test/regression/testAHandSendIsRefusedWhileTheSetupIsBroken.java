package regression;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.event.MenuListener;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyMenu;
import org.traincontrol.gui.autonomy.ReturnHomeMenuItem;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Menus;
import support.Questions;
import support.Reflect;
import support.SandboxedWindow;
import support.SourceOf;
import support.StationDoors;
import support.TestStation;

/**
 * A train is not sent by hand while the setup has errors, any more than autonomy is started (MT-263): the same
 * question, `autonomyHasErrors`, is asked at both hand doors and at the two run doors that dispatch without Start.
 * Asked of the words, then of the doors, as `testTheRefusalToStartSaysWhichThing` asks Start's.
 *
 * MUTATION: take the refusal out of either door, or ask it after the reversal question, and the second claim fails
 * naming the door; make the window's rule answer nothing for a broken setup, or invert its guard, and the window's
 * claim does (the first claim asks only the words).
 *
 * @author Adam
 */
public class testAHandSendIsRefusedWhileTheSetupIsBroken
{
    private static final String REFUSAL = "whyAHandSendIsRefused()";

    /** The one gate every sending door asks, which asks REFUSAL for every door but Start. */
    private static final String GATE = "refusedToSendATrain(false, ";

    /**
     * The setup's own words, with however many things there are to deal with - and never autonomy's.
     */
    @Test
    public void testTheRefusalSaysWhatIsWrongWithTheSetup()
    {
        assertEquals(said(2, 0), I18n.f("autosetup.ui.errorCannotBuildDetail", 2),
            "with two error findings a hand send is not refused naming the two things to deal with");

        assertEquals(said(0, 3), I18n.f("autosetup.ui.errorCannotBuildDetail", 3),
            "with three problems that stop the setup being built, a hand send does not name the three");

        assertEquals(said(0, 1), I18n.t("autosetup.ui.errorCannotBuildDetailOne"),
            "one problem is not named in the singular");

        // A SETUP THAT WILL NOT BUILD WITH NO FINDING MADE OF IT is still refused, and in words: `hasErrors()` is wider
        // than either count, which is MT-263's own first finding.
        assertEquals(said(0, 0), I18n.t("autosetup.ui.errorCannotBuildDetailOne"),
            "a broken setup with neither count above zero is not refused in the setup's words");

        for (int errors = 0; errors < 3; errors++)
        {
            String words = said(errors, 0);

            assertNotEquals(words, I18n.f("autolayout.ui.errorCannotStartWithErrors", errors),
                "a hand send is refused in Start's words, which say AUTONOMY cannot start - not what was pressed");

            assertNotEquals(words, I18n.t("autolayout.errorUnableToStartAutonomyWaitForTrains"),
                "a hand send over a broken setup is told to wait for the trains");
        }
    }

    /**
     * Both hand doors ask it, before the reversal question and before anything is dispatched.
     */
    @Test
    public void testBothHandDoorsAskItFirst()
    {
        // THROUGH ONE DOOR: both hand doors send through `sendATrainByHand`, and neither dispatches past it
        for (String[] hand : new String[][] {
            {"private void locAvailPathsMouseClicked(", "the Auto tab's list of paths"},
            {"private JMenuItem destinationItem(", "the track diagram's right-click destinations"}})
        {
            String body = SourceOf.codeOf(hand[0]);

            assertTrue(body.contains("sendATrainByHand("), hand[1] + " does not send through the one door both hand doors"
                + " share, so what one asks the other can miss (RLV12-B1)");

            assertFalse(body.contains("executePath(") || body.contains("executePathByHand("), hand[1] + " dispatches a train"
                + " itself, past the one door");
        }

        door("void sendATrainByHand(", "the one door both hand doors send through");

        assertTrue(SourceOf.codeOf("static String whyNoTrainMayBeSent(TrainControlUI ui").contains(REFUSAL),
            "the gate every door asks"
            + " does not ask " + REFUSAL + " - a hand send goes out over a setup Start refuses (MT-263)");

        String body = SourceOf.codeOf("static String whyAHandSendIsRefused(Main ui)");

        assertTrue(body.contains("autonomyHasErrors()"), REFUSAL + " does not ask autonomyHasErrors(), the question"
            + " Start is refused on - so a hand send and Start can disagree about the same setup: " + body);
    }

    /**
     * The two run doors that move trains without Start - Execute Timetable and Return Home - ask it too, before they
     * gray anything or dispatch: with the graph broken both drove trains over the stale railway.
     *
     * MUTATION: take the refusal out of either run door.
     */
    @Test
    public void testTheRunDoorsAskItToo()
    {
        for (String[] door : new String[][] {
            {"private void executeTimetableActionPerformed(", "this.executeTimetable.setEnabled(false);", "Execute Timetable"},
            {"public void requestReturnToHome()", "loadReturnToHomeTimetable(", "Return Home",
                "public final class ReturnHomeController"}})
        {
            String body = door.length > 3 ? SourceOf.codeOf(door[3], door[0]) : SourceOf.codeOf(door[0]);

            int asked = body.indexOf(GATE);
            int acts = body.indexOf(door[1]);

            assertTrue(acts >= 0, "precondition: " + door[2] + " no longer does " + door[1]);

            assertTrue(asked >= 0 && asked < acts, door[2] + " runs trains without asking " + GATE + " - over a setup"
                + " Start refuses (TDU-B1)");
        }
    }

    /**
     * The window refuses while its setup has an error, and not once it is mended - asked of a real window, not of the
     * words.  The doors ask the window's own method, whose guard decides: inverted, or answering nothing, it left both
     * claims above green while no hand send was ever refused.
     *
     * MUTATION: invert the window's guard, or have it answer nothing, and this fails.
     */
    @Test
    public void testABrokenSetupIsRefusedAndAMendedOneIsNot() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            // RETURN HOME OFFERED BEFORE ANYTHING IS BROKEN: otherwise the item is grayed for that, and the
            // grayed state below says nothing about the setup.
            MainWindow.call(ui, "awaitReturnHomeTriage", 30000L);

            Map<String, String> seen = new HashMap<>();

            // ON THE EVENT THREAD, where the editor makes every setup change - the window's own work reads the setup
            // there, and a change made from this thread raced it.
            Components.run(() ->
            {
                AutonomySession session = ui.getAutonomySession();

                TileKey station = aStationOf(session);

                if (station == null) return;

                String name = session.getStore().getPointName(station);

                seen.put("hand before", String.valueOf(ui.whyAHandSendIsRefused()));
                seen.put("menu before", String.valueOf(ui.whyStartAndAHandSendAreRefused()[1]));
                seen.put("offered before", String.valueOf(ui.isReturnHomeOffered()));

                // BROKEN: a station with no name is an error.
                session.getStore().setPointName(station, "");
                session.rebuild();

                try
                {
                    seen.put("errors", String.valueOf(ui.autonomyHasErrors()));
                    seen.put("hand broken", String.valueOf(ui.whyAHandSendIsRefused()));

                    // From the one reading the menu takes, checked against the two rules it stands for.
                    String[] both = ui.whyStartAndAHandSendAreRefused();

                    seen.put("one reading", String.valueOf(
                        both[0].equals(MainWindow.<String>call(ui, "whyAutonomyWillNotStart"))
                        && both[1] != null && both[1].equals(ui.whyAHandSendIsRefused())));

                    // AND THE RIGHT-CLICK RETURN HOME ITEM: grayed, with the setup's sentence, which the menu hands it
                    // where Start is grayed.
                    JPopupMenu menu = new JPopupMenu();

                    Reflect.call(ReturnHomeMenuItem.class, null, "addReturnHomeItem", menu, ui, both[1]);

                    JMenuItem item = (JMenuItem) menu.getComponent(0);

                    seen.put("item", String.valueOf(item.isEnabled()));
                    seen.put("tooltip", String.valueOf(item.getToolTipText()));
                }
                finally
                {
                    session.getStore().setPointName(station, name);
                    session.rebuild();
                }

                seen.put("hand mended", String.valueOf(ui.whyAHandSendIsRefused()));
            });

            assertNotNull(seen.get("hand before"),
                "precondition: the frozen railway opened no setup with a named station in the window");

            assertEquals(seen.get("hand before"), "null",
                "precondition: the frozen railway's setup is refused before anything is"
                + " broken, so nothing below is about breaking it");

            assertEquals(seen.get("errors"), "true", "precondition: an unnamed station is not an error");

            assertEquals(seen.get("menu before"), "null",
                "the menu's one reading refuses a hand send over a setup nothing is wrong"
                + " with (ADU2-C5)");

            assertEquals(seen.get("one reading"), "true",
                "over a broken setup, the menu's one reading does not say what Start's rule"
                + " and the hand doors' rule say (ADU2-C5)");

            assertNotEquals(seen.get("hand broken"), "null",
                "with the setup broken, the window lets a hand send through - MT-263:"
                + " \"trains can still be moved manually ... which should throw an error instead\"");

            assertEquals(seen.get("hand mended"), "null", "with the setup mended, a hand send is still refused");

            // The item grayed with the setup's sentence, the buttons live and explaining, as Start's is.
            assertEquals(seen.get("offered before"), "true",
                "precondition: Return Home is not offered on the frozen railway before anything"
                + " is broken, so its item is greyed for that and nothing below is about the setup (ADU-C6)");

            assertEquals(seen.get("item"), "false",
                "with the setup broken, the right-click Return Home item is offered and"
                + " every click refused (TDU2-C3)");

            assertTrue(seen.get("tooltip").startsWith("<html"),
                "the greyed Return Home item's tooltip is not wrapped as Start's is"
                + " (ADU-C4): " + seen.get("tooltip"));

            assertEquals(readable(seen.get("tooltip")), seen.get("hand broken"),
                "the greyed Return Home item does not say what is wrong with"
                + " the setup (TDU2-C3)");
        });
    }

    /**
     * A setup that is there and will not read is said to be unreadable, with the reason, not called a layout with no
     * folder to keep one in: `getAutonomySession` once caught every failure and returned null, so an unparsable
     * setup.json, one from a newer TrainControl, or an unreadable configuration all read as "needs a local layout
     * folder".  A real window and its Autonomy menu, on a sandboxed copy whose setup.json is not JSON; nothing is
     * pressed, and the file is as it was (an unreadable setup may not be written over).
     *
     * MUTATION: forget the reason in `getAutonomySession`'s catch, or take either session-null reason out of
     * `whyTheTrainsCannotBePlacedAtTheirHomes`.
     */
    @Test
    public void testASetupThatWillNotReadIsNotCalledMissing() throws Exception
    {
        Display.needed("the window needs a display");

        final SandboxedWindow sandboxed = new SandboxedWindow();

        try
        {
            File folder = sandboxed.hold(LayoutSandbox.open()).getFolder();

            File setup = new File(folder, "config/autonomy/setup.json");

            assertTrue(setup.isFile(), "precondition: the fixture has no setup.json to break, so nothing below is about"
                + " one that will not read");

            byte[] broken = "{ this is not a setup".getBytes(StandardCharsets.UTF_8);

            Files.write(setup.toPath(), broken);

            final TrainControlUI ui = sandboxed.openWindow(TestStation.simulatedInDebug());

            final CountDownLatch settled = new CountDownLatch(1);

            ui.whenTilesSettled(settled::countDown);

            settled.await(30, TimeUnit.SECONDS);

            final String[] said = new String[5];

            final List<String> items = new ArrayList<>();

            Components.run(() ->
            {
                said[0] = String.valueOf(ui.getAutonomySession());
                said[1] = String.valueOf(ui.editorWindows().whyAutonomyEditorCannotOpen());
                said[2] = String.valueOf(ui.whyTheSetupCannotBeRead());
                said[4] = ui.whyTheTrainsCannotBePlacedAtTheirHomes();

                // THE AUTONOMY MENU, built as it is when it is opened
                AutonomyMenu menu = new AutonomyMenu(ui);

                for (MenuListener listener : menu.getMenuListeners()) listener.menuSelected(null);

                for (int i = 0; i < menu.getItemCount(); i++)
                {
                    JMenuItem item = menu.getItem(i);

                    if (item == null) continue;

                    items.add(item.getText());

                    if (!item.isEnabled() && item.getToolTipText() != null) said[3] = item.getToolTipText();
                }
            });

            assertEquals(said[0], "null", "precondition: a setup.json that is not JSON opened, so nothing below is about"
                + " one that will not");

            assertNotEquals(said[1], "layout.ui.errorEditingOnlySupportedForLocalFiles", "precondition: the sandbox is not"
                + " read as a local layout, so the refusal is about that");

            assertNotEquals(said[1], "autosetup.ui.errorNoSetupToEdit", "a setup that is there and will not read is"
                + " refused as a layout with no folder TrainControl can write to (GSP-B2)");

            assertNotEquals(said[2], "null", "the reason the setup would not read was not kept, so no door can say it"
                + " (GSP-B2)");

            assertEquals(said[4], I18n.f("autosetup.ui.errorSetupUnreadable", said[2]), "Place All Trains at Their Homes"
                + " does not say why the setup would not read");

            // A layout folder that is gone has no setup to edit, and is not an unreadable one
            File away = new File(folder.getParentFile(), folder.getName() + "-away");

            assertTrue(folder.renameTo(away), "precondition: the sandbox folder would not move");

            try
            {
                String gone = Components.onTheEventThread(() -> ui.whyTheTrainsCannotBePlacedAtTheirHomes());

                assertEquals(gone, I18n.t("autosetup.ui.errorNoSetupToEdit"), "with no folder to keep a setup in,"
                    + " Place All Trains at Their Homes does not say there is no setup to edit");
            }
            finally
            {
                assertTrue(away.renameTo(folder), "the sandbox folder would not move back");
            }

            assertFalse(items.contains(I18n.t("autosetup.ui.menuNoSetupPossible")), "the Autonomy menu says autonomy"
                + " needs a layout stored on this computer, on one that is (GSP-B2): " + items);

            assertNotNull(said[3], "the Autonomy menu's greyed line does not say why the setup would not read (GSP-B2): "
                + items);

            assertTrue(Arrays.equals(Files.readAllBytes(setup.toPath()), broken), "the setup that would not"
                + " read was written over");
        }
        finally
        {
            sandboxed.close();
        }
    }

    /**
     * The right-click menu asks the setup once where Start is offered: the Return Home item is handed the hand doors'
     * sentence, worked out only where Start is grayed (`AutonomySession.check()` is not cached and the menu is built on
     * the event thread).  Start offered means no errors, so the sentence is null without asking.
     *
     * MUTATION: have the item ask the setup itself again.
     */
    @Test
    public void testTheMenuAsksTheSetupOnceWhereStartIsOffered()
    {
        // The menu is built by its constructor; the Return Home item is the whole of ReturnHomeMenuItem's file.
        String menu = SourceOf.codeOf("private DiagramAutonomyContextMenu(Main ui,\n");
        String item = SourceOf.codeOf("final class ReturnHomeMenuItem");

        assertTrue(menu.contains("canStart ? null : ui.whyStartAndAHandSendAreRefused()"), "the right-click menu does"
            + " not work Start's and the hand doors' sentences out together from Start's answer (ADU-C3, ADU2-C5)");

        // Over the block that builds Start's item and Return Home's.  A destination item asks again when it is CLICKED,
        // which is its guard (MT-263) and stays.
        int from = menu.indexOf("boolean canStart = ui.canStartAutonomy();");
        int to = menu.indexOf("ReturnHomeMenuItem.addReturnHomeItem(this, ui, broken)");

        assertTrue(from >= 0 && to > from, "precondition: the block that builds Start's item and Return Home's is not"
            + " where it was");

        String building = menu.substring(from, to);

        assertFalse(building.contains("ui.whyAutonomyWillNotStart()") || building.contains("ui.whyAHandSendIsRefused()"),
            "the right-click menu asks the setup again for one of the two sentences, over a broken setup (ADU2-C5)");

        assertTrue(menu.contains("ReturnHomeMenuItem.addReturnHomeItem(this, ui, broken)"), "the right-click menu does not"
            + " hand the Return Home item the sentence it worked out (ADU-C3)");

        // AND EACH SENTENCE GOES WHERE IT BELONGS: Start's to Start's tooltip, the hand doors' to Return Home.
        assertTrue(building.contains("TooltipText.wrapped(why[0])") && menu.contains("String broken = why == null ? null : why[1];"),
            "the right-click menu hands one of the two sentences to the wrong item, or drops it (ADU2-C5)");

        assertFalse(item.contains("whyAHandSendIsRefused("), "the Return Home item asks the whole setup check itself, on"
            + " every right-click (ADU-C3)");
    }

    /**
     * Both hand doors say when a train would run into its own tail, after the berth's refusal and before the reversal
     * question (MT-262).
     *
     * MUTATION: take the own-tail question out of `RouteSearch.whyItCannotFit`, and this fails.
     */
    @Test
    public void testBothHandDoorsSayWhenATrainWouldMeetItsOwnTail()
    {
        // ONE PLACE FOR BOTH: the standing rules are `RouteSearch.whyItCannotFit`, which the one hand door asks before
        // the reversal question
        String body = SourceOf.codeOf("String whyItCannotFit(List<Edge> path, Locomotive loc, OnePass pass)");

        int berth = body.indexOf("whyABerthCannotHoldIt(");
        int ownTail = body.indexOf("whyItWouldMeetItsOwnTail(");

        assertTrue(berth > 0, "precondition: the standing rules no longer ask the berth rule");

        assertTrue(ownTail > berth, "the hand doors do not say when a train would run into its own tail (OB-294) - the"
            + " send is refused at dispatch with \"check the log\"");

        String send = SourceOf.codeOf("void sendATrainByHand(");

        int asked = send.indexOf("whyItCannotFit(");
        int question = send.indexOf("ManualReversalPrompt.forJourney(");

        assertTrue(asked > 0 && question > asked, "the one hand door asks the reversal question before the standing"
            + " rules, or not at all - a question about a journey that is going to be refused reads as answered");

        // AND OVER THE MAIN WINDOW (MT-703): the diagram's menu handed in its own window, which it has left by the time
        // an item runs, and the question opened under an always-on-top main window
        assertTrue(send.substring(question, send.indexOf(";", question)).replaceAll("\\s+", "")
            .startsWith("ManualReversalPrompt.forJourney(getAutonomySession(),this,"), "the one hand door asks whether"
            + " to keep the direction over a window other than the main one - from the diagram's menu, a window the"
            + " closed menu has left, so the question opens under an always-on-top main window");

        // AND IT GIVES THE QUESTION THE RAILWAY: without it the operator is asked where no copy of the square
        // faces on from the train's approach, and the arrival turns the train whatever was answered
        assertTrue(send.substring(question, send.indexOf(";", question)).replaceAll("\\s+", "").endsWith(",railway)"),
            "the one hand door does not give the reversal question the railway, so it asks where the answer could not be"
            + " honoured (RSA49-A1)");
    }

    /**
     * Over the break MT-263, MT-573 and MT-580 make - 4 - Combined switched back on, whose sensors repeat the other
     * pages' - every door that would move a train says why it will not, each in its own words, and no train moves.
     *
     * MUTATION: take the refusal out of Return Home or Execute Timetable, hand Return Home's item Start's sentence,
     * offer Start's item live, or have Start's press say something other than its tooltip, and this fails naming it.
     */
    @Test
    public void testTheEntriesBreakIsRefusedAtEveryDoor() throws Exception
    {
        final boolean[] broke = new boolean[1];

        SandboxedWindow.with("live-snapshot", ui ->
        {
            // RETURN HOME OFFERED BEFORE ANYTHING IS BROKEN (MT-573): a train is away from its home, so a grayed item
            // or a refused press below is about the setup.
            MainWindow.call(ui, "awaitReturnHomeTriage", 30000L);

            // Each of the window's own questions is answered OK
            try (Answering answering = Answering.start(question -> null))
            {
                everyDoorRefuses(ui, broke, answering);
            }
        },
        ui ->
        {
            if (broke[0]) Components.run(() -> excludeCombined(ui, true));
        });
    }

    /** What the claim above asks of its window; `broke` says when the setup has been broken. */
    private static void everyDoorRefuses(TrainControlUI ui, boolean[] broke, Answering answering) throws Exception
    {
        final Map<String, String> seen = new HashMap<>();

        // THE ENTRIES' BREAK, on the event thread where the editor makes it: the Exclude Page box's own call.
        final TileKey station = Components.onTheEventThread(() ->
        {
            AutonomySession session = ui.getAutonomySession();

            if (session == null) return null;

            seen.put("excluded", String.valueOf(session.getStore().getExcludedPages().contains(COMBINED)));
            seen.put("offered", String.valueOf(ui.isReturnHomeOffered()));

            TileKey found = aStationOf(session);

            excludeCombined(ui, false);

            broke[0] = true;

            seen.put("errors", String.valueOf(ui.autonomyErrorCount()));
            seen.put("start", String.valueOf(MainWindow.<String>call(ui, "whyAutonomyWillNotStart")));
            seen.put("hand", String.valueOf(ui.whyAHandSendIsRefused()));

            return found;
        });

        assertEquals(seen.get("excluded"), "true", "precondition: the frozen railway does not have " + COMBINED
            + " switched off, so switching it on is not the entries' break");

        assertEquals(seen.get("offered"), "true", "precondition: Return Home is not offered on the frozen railway"
            + " before anything is broken, so a greyed item or a refused press says nothing about the setup (ADU-C6)");

        assertNotNull(station, "precondition: the frozen railway has no station to right-click");

        final int errors = Integer.parseInt(seen.get("errors"));

        assertTrue(errors > 0, "precondition: switching " + COMBINED + " on is no error on the frozen railway (OB-150),"
            + " so nothing below is about the entries' break");

        final Map<String, String> before = whereTheTrainsAre(ui.getModel().getAutoLayout());

        // THE RIGHT-CLICK MENU, built as a right-click builds it.  Not shown: the test's window is not on screen, and
        // `showFor` shows only over a showing window.
        final JPopupMenu menu = StationDoors.diagramMenu(ui, station);

        Components.run(() ->
        {
            seen.put("startItem", itemSays(menu, I18n.t("autolayout.ui.menuSimulateAutonomy")));
            seen.put("homeItem", itemSays(menu, I18n.t("autolayout.ui.menuReturnToHome")));
        });

        // THE BUTTONS, pressed.  Each is left live over a broken setup and explains at the press.
        for (String button : new String[] {"startAutonomy", "returnHomeButton", "executeTimetable"})
        {
            press(ui, button, answering, seen);
        }

        // NOTHING DISPATCHED: a refused press that had sent a train anyway would show it here by now.
        Thread.sleep(2000);

        Components.drain(1);

        final Layout layout = ui.getModel().getAutoLayout();

        seen.put("running", String.valueOf(layout.isRunning()));
        seen.put("active", String.valueOf(layout.getActiveLocomotives().keySet()));

        final String start = seen.get("start");
        final String hand = seen.get("hand");

        // MT-263: Start names the error count, and never says to wait for the trains.
        assertEquals(start, I18n.f("autolayout.ui.errorCannotStartWithErrors", errors), "over the entries' break Start's"
            + " sentence does not name the " + errors + " error(s) (MT-263, ADD2-C1)");

        assertNotEquals(start, I18n.t("autolayout.errorUnableToStartAutonomyWaitForTrains"), "over the entries' break"
            + " Start says to wait for trains that are not running (MT-263)");

        assertEquals(seen.get("startItem"), "false|" + start, "over the entries' break the right-click Start item is"
            + " not greyed with Start's sentence (MT-263 step 2, MT-580 step 4)");

        assertEquals(seen.get("startAutonomy.pressed"), "true", "precondition: the Start Autonomy button is greyed over"
            + " a broken setup, where it is left live to explain (OB-050)");

        assertEquals(seen.get("startAutonomy.said"), start, "pressing Start over the entries' break does not say what"
            + " its greyed item says (MT-263 step 3)");

        assertEquals(seen.get("startAutonomy.after"), "true", "a refused Start press left the button dead");

        // MT-573 and MT-580: the setup's own sentence, which names how many things there are, and not Start's.
        assertEquals(hand, said(errors, 0), "over the entries' break the doors that"
            + " move trains without Start are not refused in the setup's own words, with the count");

        assertNotEquals(hand, start, "Return Home's refusal is Start's sentence, which is about the wrong button"
            + " (ADU-C5)");

        assertEquals(seen.get("homeItem"), "false|" + hand, "over the entries' break the right-click Return Home item is"
            + " not greyed with the setup's sentence (MT-580 step 4)");

        assertEquals(seen.get("returnHomeButton.pressed"), "true", "precondition: the Return Home button is greyed with a"
            + " train away from home, so pressing it says nothing about the setup");

        assertEquals(seen.get("returnHomeButton.said"), hand, "pressing Return Home over the entries' break does not"
            + " say the setup cannot be used yet (MT-573 step 3)");

        assertEquals(seen.get("executeTimetable.pressed"), "true", "precondition: Execute Timetable is greyed on the"
            + " frozen railway, so pressing it says nothing about the setup");

        assertEquals(seen.get("executeTimetable.said"), hand, "pressing Execute Timetable over the entries' break does"
            + " not say what Return Home says (MT-573 step 4)");

        assertEquals(seen.get("executeTimetable.after"), "true", "a refused Execute Timetable press left the button"
            + " dead (MT-573 step 4)");

        assertEquals(seen.get("running"), "false", "a train is running after every door refused (MT-573 step 3)");

        assertEquals(seen.get("active"), "[]", "a train was dispatched after every door refused (MT-573 step 3)");

        assertEquals(whereTheTrainsAre(layout), before, "a train moved after every door refused (MT-573 step 3)");

        assertTrue(answering.asked().size() == 3, "the three presses raised other dialogs as well, or fewer: "
            + answering.asked());
    }

    /** The page MT-263, MT-573 and MT-580 switch back on to break the setup: it repeats the other pages' sensors. */
    private static final String COMBINED = "4 - Combined";

    /**
     * Presses one of the window's buttons as a click does, and records whether it could be pressed, the first thing the
     * dialog it raised said, and whether it is still live afterwards.
     */
    private static void press(TrainControlUI ui, String field, Answering answering, Map<String, String> seen)
        throws Exception
    {
        final JButton button = MainWindow.part(ui, field);

        boolean live = Components.onTheEventThread(button::isEnabled);

        seen.put(field + ".pressed", String.valueOf(live));

        if (!live) return;

        int count = answering.asked().size();

        Components.press(button);

        boolean answered = answering.awaitAsked(count + 1, 30000);

        // The dialog has closed once the event thread is back.
        Questions.awaitAnswered();
        Components.drain(4);

        seen.put(field + ".said", answered ? answering.asked().get(count) : "nothing");
        seen.put(field + ".after", String.valueOf(Components.onTheEventThread(button::isEnabled)));
    }

    /** Switches the page that repeats the others' sensors off or on, as the Exclude Page box does. */
    private static void excludeCombined(TrainControlUI ui, boolean excluded)
    {
        ui.getAutonomySession().setPageExcluded(COMBINED, excluded);
        ui.getAutonomySession().rebuild();
    }

    /** One of the setup's stations, or null when it has none or there is no setup. */
    private static TileKey aStationOf(AutonomySession session)
    {
        TileKey station = null;

        if (session == null) return null;

        for (TileKey key : session.getStore().getNamedTiles())
        {
            if (session.getStore().isStation(key)) station = key;
        }

        return station;
    }

    /** Every train autonomy runs, and the Point it stands at. */
    private static Map<String, String> whereTheTrainsAre(Layout layout)
    {
        Map<String, String> where = new TreeMap<>();

        for (Locomotive loc : layout.getLocomotivesToRun())
        {
            Point at = layout.getLocomotiveLocation(loc);

            where.put(loc.getName(), at == null ? "nowhere" : at.getName());
        }

        return where;
    }

    /** "enabled|tooltip as read", with the tooltip's markup taken off, or "none" where the menu has no such item. */
    private static String itemSays(JPopupMenu menu, String label)
    {
        JMenuItem item = Menus.direct(menu, label);

        return item == null ? "none" : item.isEnabled() + "|" + readable(item.getToolTipText());
    }

    /** A tooltip as it reads, its markup taken off. */
    private static String readable(String tooltip)
    {
        return tooltip == null ? "null" : tooltip.replaceAll("<[^>]*>", "").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&amp;", "&");
    }

    private static void door(String handler, String what)
    {
        String body = SourceOf.codeOf(handler);

        int asked = body.indexOf(GATE);

        assertTrue(asked >= 0, what + " sends a train without asking " + GATE + " - MT-263, \"trains can still be"
            + " moved manually ... which should throw an error instead\"");

        int question = body.indexOf("ManualReversalPrompt.forJourney(");
        // Written above the gate among the door's own questions, it is asked where these are called (FR-357)
        int own = body.indexOf("refused = () ->");
        if (own >= 0 && own < question && question < asked) question = body.indexOf("refused.getAsBoolean()");
        // THE DISPATCH, by either name: a hand send goes out through executePathByHand, which marks it as one for the cap
        // on trains out
        int plain = body.indexOf("executePath(");
        int byHand = body.indexOf("executePathByHand(");
        int dispatch = plain < 0 ? byHand : byHand < 0 ? plain : Math.min(plain, byHand);

        assertTrue(question < 0 || asked < question, what + " asks which way the train should face before it"
            + " refuses the send - a question about a journey that is going to be refused reads as answered");

        assertTrue(dispatch >= 0 && asked < dispatch, what + " dispatches before it asks " + GATE);
    }

    private static String said(int errors, int blocking)
    {
        return Reflect.call(TrainControlUI.class, null, "whyAHandSendIsRefused", errors, blocking);
    }
}
