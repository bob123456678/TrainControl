package regression;

import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.Answering;
import static support.AutonomyPanel.closeTheEditor;
import static support.AutonomyPanel.openTheEditorFor;
import support.Components;
import support.LayoutSandbox;
import static support.LogTap.logged;
import support.MainWindow;
import support.Menus;
import support.Reflect;
import support.SandboxedWindow;
import support.Scenario;
import support.Settle;

/**
 * Right-clicking Return Home offers to put the trains at their homes without moving them (FR-129), after a
 * confirmation, and only when nothing is running.  One question, `whyTheTrainsCannotBePlacedAtTheirHomes`, grays the
 * item and refuses its press, asked again after the confirmation.
 *
 * @author Adam
 */
public class testReturnHomeRightClickPlacesTheTrainsAtHome
{
    private static final String RAILWAY = "live-snapshot";

    private static JButton returnHomeButton(TrainControlUI ui)
    {
        return MainWindow.part(ui, "returnHomeButton");
    }

    /** The menu the last right-click on the button made, or null. */
    private static JPopupMenu lastMenu(TrainControlUI ui)
    {
        return MainWindow.call(ui, "returnHomePopupForTest");
    }

    /** A right-click on the button, delivered as the mouse delivers it - to a grayed button too. */
    private static void rightClick(TrainControlUI ui)
    {
        final JButton button = returnHomeButton(ui);

        Components.run(() -> button.dispatchEvent(new MouseEvent(button, MouseEvent.MOUSE_PRESSED,
            System.currentTimeMillis(), InputEvent.BUTTON3_DOWN_MASK, 5, 5, 1, true, MouseEvent.BUTTON3)));
    }

    /** The menu a right-click on the button opens, which holds Run Trains to Their Homes and, below it, Place All. */
    private static JPopupMenu theMenu(TrainControlUI ui)
    {
        JPopupMenu last = lastMenu(ui);

        rightClick(ui);

        JPopupMenu popup = lastMenu(ui);

        assertNotNull(popup, "a right-click on Return Home opened no menu");

        assertNotSame(popup, last, "a right-click on Return Home, with the button "
            + (returnHomeButton(ui).isEnabled() ? "enabled" : "greyed") + ", opened no new menu");

        assertEquals(popup.getComponentCount(), 2, "the menu holds more or less than the two items");

        return popup;
    }

    /** Place All Trains at Their Homes, with the count of homes, in the popup of a new right-click. */
    private static JMenuItem theItem(TrainControlUI ui)
    {
        return itemSaying(theMenu(ui), I18n.f("autolayout.ui.menuPlaceEveryTrainAtHome",
            ui.getAutonomySession().trains().homesToPlace().size()));
    }

    /** Run Trains to Their Homes, in the popup of a new right-click. */
    private static JMenuItem theRunItem(TrainControlUI ui)
    {
        return itemSaying(theMenu(ui), I18n.t("autolayout.ui.menuRunTrainsToTheirHomes"));
    }

    /** The item of the Return Home menu that says this, found by its words rather than its place (FR-136 Phase 6). */
    private static JMenuItem itemSaying(JPopupMenu menu, String text)
    {
        JMenuItem item = Menus.find(menu, text);

        assertNotNull(item, "the Return Home menu has no item saying \"" + text + "\": " + Menus.texts(menu));

        return item;
    }

    /** A tooltip's words, without the markup that wraps it. */
    private static String plain(String tip)
    {
        return tip == null ? null : tip.replaceAll("<[^>]*>", "").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&amp;", "&");
    }

    /**
     * The menu offers the item with the number of homes, on a button that is enabled and on one that is grayed - Swing
     * delivers the mouse to a disabled button, and a right-click that did nothing would not say why.
     *
     * MUTATION: open the menu only when the button is enabled, leave the count out of the label, or drop the
     * `isShowing()` check in `installMenu`, and this fails.
     */
    @Test
    public void testARightClickOffersToPlaceTheTrainsAtTheirHomes() throws Exception
    {
        SandboxedWindow.with(RAILWAY, ui ->
        {
            int homes = ui.getAutonomySession().trains().homesToPlace().size();

            assertTrue(homes > 0, "precondition: no train of the live snapshot has a home");

            final JButton button = returnHomeButton(ui);

            for (boolean enabled : new boolean[] {true, false})
            {
                Components.run(() -> button.setEnabled(enabled));

                JMenuItem item = theItem(ui);

                assertEquals(item.getText(), I18n.f("autolayout.ui.menuPlaceEveryTrainAtHome", homes),
                    "the menu does not offer Place All Trains at Their Homes, with its count, with the button "
                    + (enabled ? "enabled" : "greyed"));

                assertTrue(item.isEnabled(), "the item is greyed at rest, with homes to place and the button "
                    + (enabled ? "enabled" : "greyed") + ": " + item.getToolTipText());

                // ABOVE it, and the button's own state and reason (FR-129)
                JMenuItem run = (JMenuItem) lastMenu(ui).getComponent(0);

                assertEquals(run.getText(), I18n.t("autolayout.ui.menuRunTrainsToTheirHomes"),
                    "the first item of the menu is not Run Trains to Their Homes, above Place All Trains at Their Homes");

                assertEquals(run.isEnabled(), enabled, "Run Trains to Their Homes is not enabled exactly when the button is,"
                    + " with the button " + (enabled ? "enabled" : "greyed"));

                if (!enabled)
                {
                    assertEquals(run.getToolTipText(), button.getToolTipText(),
                        "the greyed Run Trains to Their Homes does not say what the button says");
                }
            }

            // A BUTTON NOT ON SCREEN has nowhere to open the menu, and a right-click on it must not throw
            final JPopupMenu before = lastMenu(ui);

            Components.run(() -> button.setVisible(false));

            rightClick(ui);

            assertNotSame(lastMenu(ui), before, "a right-click on a hidden Return Home built no menu");
            assertFalse(lastMenu(ui).isShowing(), "the menu opened over a button that is not on screen");
        });
    }

    /**
     * The item is grayed, with the reason, while autonomy, Return Home or a route runs, while an editor is open and
     * when no train has a home - and a press that arrives after one of them began says why and changes nothing.
     *
     * MUTATION: leave any one of the cases out of `whyTheTrainsCannotBePlacedAtTheirHomes`, or let the press skip the
     * question, and this fails naming it.
     */
    @Test
    public void testTheItemIsGreyedWithItsReasonUnlessNothingIsRunning() throws Exception
    {
        SandboxedWindow.with(RAILWAY, ui ->
        {
            final MarklinControlStation model = (MarklinControlStation) ui.getModel();
            final AutonomySession session = ui.getAutonomySession();
            final Layout layout = model.getAutoLayout();

            assertNull(ui.whyTheTrainsCannotBePlacedAtTheirHomes(), "precondition: at rest, with homes, the item is refused");

            final String running = I18n.t("ui.main.tooltip.placeAtHomesWhileRunning");

            whileItRuns(layout, () -> greyedWith(ui, running, "autonomy running"));

            // RETURN HOME, as the window marks it on the railway
            layout.setStagingInProgress(true);

            try
            {
                greyedWith(ui, running, "Return Home running");
            }
            finally
            {
                layout.setStagingInProgress(false);
            }

            whileARouteRuns(model, () -> greyedWith(ui, running, "a route running"));

            assertNull(ui.whyTheTrainsCannotBePlacedAtTheirHomes(), "precondition: the railway is at rest again");

            // A PRESS THAT ARRIVES AFTER A RUN BEGAN: the menu was built at rest
            final Map<TileKey, String> before = new LinkedHashMap<>(session.trains().placementsAutonomyWillWrite());

            final JMenuItem stale = theItem(ui);

            assertTrue(stale.isEnabled(), "precondition: the item is greyed at rest");

            whileItRuns(layout, () ->
            {
                List<String> asked = press(stale, message -> Answering.pressAt(0));

                assertEquals(asked, Collections.singletonList(running), "the item pressed during a run did not say why it did"
                    + " nothing, or asked first: " + asked);
            });

            assertEquals(session.trains().placementsAutonomyWillWrite(), before, "the item pressed during a run changed the setup");

            // NO TRAIN WITH A HOME
            session.trains().clearEveryHome();

            greyedWith(ui, I18n.t("autosetup.ui.infoNoHomesToPlace"), "no train having a home");

            // AN EDITOR HOLDING THE SETUP
            withAnEditorOnTheMainPage(ui, () -> greyedWith(ui, I18n.t("autosetup.ui.menuEditorOpen"), "an editor open"));

            // A DIAGRAM RELOAD UNDER WAY
            final AtomicInteger reloads = MainWindow.part(ui, "refreshesUnderWay");

            reloads.incrementAndGet();

            try
            {
                greyedWith(ui, I18n.t("autosetup.ui.errorDiagramRefreshing"), "a diagram reload");
            }
            finally
            {
                reloads.decrementAndGet();
            }
        });
    }

    /**
     * Run Trains to Their Homes is the button: pressed in the same state it gets the same answer through the same door.
     * An open editor refuses both with the one sentence, and the item does not start a run the button would not.
     *
     * MUTATION: have the item do anything but call the button's `requestReturnToHome`, and the two answers differ.
     */
    @Test
    public void testRunTrainsToTheirHomesIsTheButtonItself() throws Exception
    {
        SandboxedWindow.with(RAILWAY, ui ->
        {
            final JButton button = returnHomeButton(ui);

            Components.run(() -> button.setEnabled(true));

            withAnEditorOnTheMainPage(ui, () ->
            {
                final JMenuItem run = theRunItem(ui);

                assertTrue(run.isEnabled(), "precondition: the item is greyed with the button enabled");

                List<String> byButton = press(button, message -> Answering.pressAt(0));
                List<String> byItem = press(run, message -> Answering.pressAt(0));

                assertEquals(byButton.size(), 1, "precondition: the button, with an editor open, did not refuse once: "
                    + byButton);

                assertEquals(byItem, byButton, "Run Trains to Their Homes did not meet the same refusal as the button");
            });
        });
    }

    /** Does this with the layout editor open on the first square of the main page, and closes it. */
    private static void withAnEditorOnTheMainPage(TrainControlUI ui, Components.Action work) throws Exception
    {
        TileKey square = ui.getAutonomySession().getGraph().getTiles().keySet().stream()
            .filter(tile -> "1 - Main".equals(tile.getPage())).findFirst().orElse(null);

        assertNotNull(square, "precondition: no square on the main page");

        openTheEditorFor(ui, square, Collections.<TileKey>emptyList());

        try
        {
            assertTrue(ui.editorWindows().isLayoutEditorOpen(), "precondition: the editor did not open");

            work.run();
        }
        finally
        {
            closeTheEditor(ui);
        }
    }

    /** Has the railway say that autonomy, or a timetable, runs, or no more. */
    private static void sayItRuns(Layout layout, boolean running)
    {
        try
        {
            Reflect.set(Layout.class, layout, "running", running);
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError(e);
        }
    }

    /** Does this while the railway says autonomy runs. */
    private static void whileItRuns(Layout layout, Components.Action work) throws Exception
    {
        sayItRuns(layout, true);

        try
        {
            work.run();
        }
        finally
        {
            sayItRuns(layout, false);
        }
    }

    /** Does this while a route, run by hand with autonomy idle, is under way. */
    private static void whileARouteRuns(MarklinControlStation model, Components.Action work) throws Exception
    {
        final String probe = "FR-129 probe route";

        List<RouteCommand> commands = Collections.singletonList(
            RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

        assertTrue(model.newRoute(probe, new ArrayList<>(commands), 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the probe route could not be made");

        try
        {
            assertTrue(model.getRoute(probe).setExecuting(), "precondition: the probe route would not run");

            work.run();
        }
        finally
        {
            model.getRoute(probe).stopExecuting();
            model.deleteRoute(probe);
        }
    }

    /** Clears every placement, then puts a train that is nobody's home on the first of the homes; the train. */
    private static String placeOnlyAStrayTrain(TrainControlUI ui, Map<TileKey, String> homes)
    {
        final AutonomySession session = ui.getAutonomySession();

        String stray = aTrainWithNoHome(ui, homes);

        session.trains().clearEveryPlacement();
        session.trains().placeLocomotive(homes.keySet().iterator().next(), stray);

        return stray;
    }

    /** The window's question and the right-click item both give this reason, and the item is grayed. */
    private static void greyedWith(TrainControlUI ui, String reason, String when) throws Exception
    {
        assertEquals(ui.whyTheTrainsCannotBePlacedAtTheirHomes(), reason, "the question does not give its reason for " + when);

        JMenuItem item = theItem(ui);

        assertFalse(item.isEnabled(), "the item is offered with " + when);

        assertTrue(item.getToolTipText() != null && item.getToolTipText().contains(reason),
            "the greyed item does not say why with " + when + ": " + item.getToolTipText());
    }

    /**
     * Answering No at the confirmation changes nothing, and the confirmation says the trains must be moved by hand.
     *
     * MUTATION: let No fall through to the placement, or drop the by-hand sentence from the text, and this fails.
     */
    @Test
    public void testNoLeavesTheSetupAsItWas() throws Exception
    {
        SandboxedWindow.with(RAILWAY, ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            Map<TileKey, String> homes = session.trains().homesToPlace();

            placeOnlyAStrayTrain(ui, homes);

            final Map<TileKey, String> before = new LinkedHashMap<>(session.trains().placementsAutonomyWillWrite());

            final JMenuItem item = theItem(ui);

            int logSize = logged().length();

            List<String> asked = press(item, message -> Answering.pressAt(1));

            assertEquals(asked.size(), 1, "pressing the item asked " + asked.size() + " questions: " + asked);

            assertTrue(asked.get(0).contains(I18n.f("autolayout.ui.confirmPlaceEveryTrainAtHomeByHand", 0, 0)
                .split("\\? ", 2)[1]), "the confirmation does not say the trains must be moved by hand: " + asked);

            assertEquals(session.trains().placementsAutonomyWillWrite(), before, "answering No changed the setup");

            assertFalse(logged().substring(logSize).contains(saidPlaced(homes.size())),
                "answering No said the trains were placed");
        });
    }

    /**
     * Answering Yes puts each homed train on its home and takes the others off, on the live setup, and the file on disk
     * has the same; the result is said in the log.
     *
     * MUTATION: skip the save, or the placement, or leave a train off the names the rebuild is told, and this fails.
     */
    @Test
    public void testYesPutsTheTrainsOnTheirHomesAndSavesIt() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the window needs a display");

        // Its own sandbox in hand, for the file the claim reads
        final SandboxedWindow sandboxed = new SandboxedWindow();

        try
        {
            sandboxed.hold(LayoutSandbox.open(Scenario.folderFor(RAILWAY)));

            final TrainControlUI ui = sandboxed.hold(SandboxedWindow.openSettled());
            final AutonomySession session = ui.getAutonomySession();

            Map<TileKey, String> homes = new LinkedHashMap<>(session.trains().homesToPlace());

            // THE TRAINS ELSEWHERE: a train with no home on a home, and the homed trains nowhere
            String stray = placeOnlyAStrayTrain(ui, homes);

            assertEquals(session.trains().placementsAutonomyWillWrite().get(homes.keySet().iterator().next()), stray,
                "precondition: the stray train was not placed");

            final JMenuItem item = theItem(ui);

            int logSize = logged().length();

            List<String> asked = press(item, message -> Answering.pressAt(0));

            assertEquals(asked.size(), 1, "pressing the item asked " + asked.size() + " questions: " + asked);

            assertHomed(session.trains().placementsAutonomyWillWrite(), homes, stray, "the live setup");

            // AND THE FILE A RELOAD READS
            AutonomySession reloaded = new AutonomySession(sandboxed.sandbox().getFolder());

            reloaded.open(LayoutSandbox.wiredPages((MarklinControlStation) ui.getModel()));

            assertHomed(reloaded.trains().placementsAutonomyWillWrite(), homes, stray, "the setup read back from disk");

            assertTrue(logged().substring(logSize).contains(saidPlaced(homes.size())), "the result was not said in the log");
        }
        finally
        {
            sandboxed.close();
        }
    }

    /**
     * The track diagram's own Bulk Tools item is the same door as Return Home's: refused while anything runs, asking
     * with the by-hand sentence, and saying its result in the log rather than on a banner the track diagram does not
     * have.
     *
     * MUTATION: let the track diagram's item ask the editor's question and say its result on the editor's banner,
     * and this fails.
     */
    @Test
    public void testTheTrackDiagramsBulkToolsItemIsTheSameDoor() throws Exception
    {
        SandboxedWindow.with(RAILWAY, ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            Map<TileKey, String> homes = new LinkedHashMap<>(session.trains().homesToPlace());

            String stray = placeOnlyAStrayTrain(ui, homes);

            // WHILE A RUN IS UNDER WAY: grayed with Return Home's reason
            whileItRuns(ui.getModel().getAutoLayout(), () ->
            {
                JMenuItem running = trackDiagramsPlaceItem(ui);

                assertFalse(running.isEnabled(), "the track diagram's item is offered while autonomy runs");

                assertTrue(running.getToolTipText() != null
                    && running.getToolTipText().contains(I18n.t("ui.main.tooltip.placeAtHomesWhileRunning")),
                    "the track diagram's greyed item does not say why: " + running.getToolTipText());
            });

            // AT REST: the by-hand question, and the result in the log
            final JMenuItem item = trackDiagramsPlaceItem(ui);

            assertTrue(item.isEnabled(), "precondition: the track diagram's item is greyed at rest");

            int logSize = logged().length();

            List<String> asked = press(item, message -> Answering.pressAt(0));

            String byHand = I18n.f("autolayout.ui.confirmPlaceEveryTrainAtHomeByHand", 987654, 876543);

            byHand = byHand.substring(byHand.indexOf("876543") + "876543".length());

            assertEquals(asked.size(), 1, "the track diagram's item asked " + asked.size() + " questions: " + asked);

            assertTrue(asked.get(0).endsWith(byHand), "the track diagram's item did not ask with the by-hand sentence: "
                + asked.get(0));

            assertHomed(session.trains().placementsAutonomyWillWrite(), homes, stray, "the live setup");

            assertTrue(logged().substring(logSize).contains(saidPlaced(homes.size())),
                "the track diagram's item did not say its result in the log");
        });
    }

    /** Place All Trains at Their Homes, from the Bulk Tools menu of the track diagram's right-click on some square. */
    private static JMenuItem trackDiagramsPlaceItem(TrainControlUI ui)
    {
        final AutonomySession session = ui.getAutonomySession();

        final String label = I18n.f("autolayout.ui.menuPlaceEveryTrainAtHome", session.trains().homesToPlace().size());

        JMenuItem found = Components.onTheEventThread(() ->
        {
            for (TileKey square : new ArrayList<>(session.getGraph().getTiles().keySet()))
            {
                JMenuItem item = Menus.find(ui.buildAutonomyTileMenu(square), label);

                if (item != null) return item;
            }

            return null;
        });

        assertNotNull(found, "no square's right-click on the track diagram offers " + label);

        return found;
    }

    /**
     * A run that begins while the confirmation is on screen stops the placement: the question is asked again after it.
     *
     * MUTATION: take the second question out of the panel's door, and this fails.
     */
    @Test
    public void testARunThatBeginsWhileTheConfirmationIsUpStopsTheChange() throws Exception
    {
        SandboxedWindow.with(RAILWAY, ui ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final Layout layout = ui.getModel().getAutoLayout();

            placeOnlyAStrayTrain(ui, session.trains().homesToPlace());

            final Map<TileKey, String> before = new LinkedHashMap<>(session.trains().placementsAutonomyWillWrite());

            final String refusal = I18n.t("ui.main.tooltip.placeAtHomesWhileRunning");

            try
            {
                List<String> asked = press(theItem(ui), message ->
                {
                    // THE RUN BEGINS WHILE THE CONFIRMATION IS UP
                    if (!message.equals(refusal)) sayItRuns(layout, true);

                    return Answering.pressAt(0);
                });

                assertEquals(asked.size(), 2, "expected the confirmation and then the refusal: " + asked);

                assertEquals(asked.get(1), refusal,
                    "the placement was not refused, or not said, once a run began under the confirmation: " + asked);

                assertEquals(session.trains().placementsAutonomyWillWrite(), before,
                    "a run began while the confirmation was up and the setup was changed all the same");
            }
            finally
            {
                sayItRuns(layout, false);
            }
        });
    }

    /** Waits until the window's Return Home triage has answered every ask, then lets the event thread paint it. */
    private static void awaitTheButton(TrainControlUI ui) throws Exception
    {
        assertTrue(MainWindow.<Boolean>call(ui, "awaitReturnHomeTriage", 30000L),
            "precondition: the Return Home triage did not settle");

        Components.drain(4);

        // What the first answer's painting asked
        MainWindow.call(ui, "awaitReturnHomeTriage", 30000L);

        Components.drain(4);
    }

    /**
     * Return Home does not say "already on its home" over a train that is paused away from its home (OB-355).
     *
     * MUTATION: let the triage count a paused train as home without saying so (answer ALREADY_HOME for it), and the
     * first reason fails.
     */
    @Test
    public void testAPausedTrainAwayFromHomeIsNotSaidToBeHome() throws Exception
    {
        SandboxedWindow.with(RAILWAY, ui ->
        {
            final AutonomySession session = ui.getAutonomySession();

            // EVERY HOMED TRAIN ON ITS HOME, by the menu's own item
            final Locomotive train = ui.getModel().getLocByName(session.trains().homesToPlace().values().iterator().next());

            press(theItem(ui), message -> Answering.pressAt(0));

            awaitTheButton(ui);

            final JButton button = returnHomeButton(ui);
            final String atHome = I18n.t("autolayout.ui.infoAllLocomotivesAlreadyHome");

            // EVERY TRAIN HOME: the at-home sentence
            assertFalse(button.isEnabled(), "precondition: Return Home is offered with every homed train on its home: "
                + button.getToolTipText());

            assertEquals(plain(button.getToolTipText()), atHome, "with every train home, the button does not say so");

            // ONE AWAY, ACTIVE: offered
            standAwayFromHome(ui.getModel().getAutoLayout(), train);

            Components.run(() -> MainWindow.call(ui, "trainsPausedChanged"));

            awaitTheButton(ui);

            assertTrue(button.isEnabled(), "Return Home is not offered with " + train.getName() + " active and away from"
                + " its home: " + button.getToolTipText());

            // PAUSED, through the door the Is Active tick and the bulk tools use
            Components.run(() -> ui.setLocomotivesActive(session, Collections.singletonList(train), false));

            awaitTheButton(ui);

            assertFalse(button.isEnabled(), "Return Home is offered with the only train away from home paused");

            assertFalse(atHome.equals(plain(button.getToolTipText())), "the button says every locomotive is home over the paused "
                + train.getName() + ", which stands away from its home");

            String why = I18n.f("autolayout.ui.infoAwayLocomotivesPaused", train.getName());

            // WRAPPED, not one line across the screen (Adam on MT-756: "The tooltip is much too wide")
            assertTrue(button.getToolTipText().contains("width"), "the paused reason is not wrapped: "
                + button.getToolTipText());

            assertEquals(plain(button.getToolTipText()), why, "the paused train away from its home is not the reason given");

            assertTrue(why.contains(train.getName()), "the reason does not name the paused train: " + why);

            JMenuItem run = theRunItem(ui);

            assertFalse(run.isEnabled(), "Run Trains to Their Homes is offered while the button is greyed");

            assertEquals(plain(run.getToolTipText()), why, "Run Trains to Their Homes does not give the button's reason");

            // SET GOING AGAIN: offered
            Components.run(() -> ui.setLocomotivesActive(session, Collections.singletonList(train), true));

            awaitTheButton(ui);

            assertTrue(button.isEnabled(), "Return Home is not offered once " + train.getName() + " is set going: "
                + button.getToolTipText());
        });
    }

    /** Stands a train on the first other station Return Home would bring it back from. */
    private static void standAwayFromHome(Layout layout, Locomotive train)
    {
        final Point home = layout.getHomeStation(train);

        assertNotNull(home, "precondition: " + train.getName() + " has no home");

        for (Point there : layout.getPoints())
        {
            if (there.getName().equals(home.getName()) || !layout.moveLocomotive(train.getName(), there.getName(), false)) continue;

            Point now = layout.getLocomotiveLocation(train);

            if (now != null && !now.isSamePlaceAs(home) && layout.triageReturnToHome() == null) return;

            layout.moveLocomotive(train.getName(), home.getName(), false);
        }

        throw new AssertionError("precondition: " + train.getName() + " could not be stood away from its home");
    }

    /** What the log says of this many trains put on their homes, up to the number taken off. */
    private static String saidPlaced(int homes)
    {
        String said = I18n.f("autosetup.ui.infoTrainsPlacedAtHome", homes, 987654);

        return said.substring(0, said.indexOf("987654"));
    }

    /** A train of the roster that is nobody's home. */
    private static String aTrainWithNoHome(TrainControlUI ui, Map<TileKey, String> homes)
    {
        for (String name : ui.getModel().getLocList())
        {
            if (!homes.containsValue(name)) return name;
        }

        throw new AssertionError("precondition: every train of the live snapshot has a home");
    }

    /** Every homed train is on its home, and the train without one is off the layout. */
    private static void assertHomed(Map<TileKey, String> placed, Map<TileKey, String> homes, String stray, String where)
    {
        for (Map.Entry<TileKey, String> home : homes.entrySet())
        {
            assertEquals(placed.get(home.getKey()), home.getValue(), home.getValue() + " is not on its home in " + where);
        }

        assertFalse(placed.containsValue(stray), stray + ", which has no home, is still on the layout in " + where);
    }

    /**
     * Presses this, answering what it asks by the rule; what was asked, once the press has done its work.  A minute, as
     * the placement rebuilds the railway and saves it.
     */
    private static List<String> press(AbstractButton pressed, Function<String, Answering.Answer> rule)
    {
        final AtomicBoolean over = new AtomicBoolean();

        try (Answering answering = Answering.start(rule))
        {
            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    pressed.doClick();
                }
                finally
                {
                    over.set(true);
                }
            });

            assertTrue(Settle.until(over::get, 60000), "the press did not finish; asked: " + answering.asked());

            Components.settle();
            Components.settle();

            return answering.asked();
        }
    }
}
