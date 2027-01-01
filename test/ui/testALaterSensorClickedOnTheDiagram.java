package ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.Conversion;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Components;
import support.Menus;
import support.Prefs;
import support.Reflect;

/**
 * Preferences &gt; Autonomy &gt; Skip Missed Sensors (FR-320), asked of the real window on the frozen
 * railway: on at first (FR-373), and with it on a click on a later sensor of a run's route on the diagram (the s88 click a user
 * makes) moves the train up to it and a click on its destination's sensor brings it in; with it off the click does not.
 */
public class testALaterSensorClickedOnTheDiagram
{
    /** The train the run is staged with, from TopMainR2Inter to TopMainR1. */
    private static final String MOVER = "2-8-4 3505 SP";

    /**
     * The item sits under Path Integrity Validation, ticked on a first start, and its tick reaches the railway, as a
     * tick of Path Integrity Validation does, each leaving the other as it was (FR-365).
     *
     * MUTATION: have `Preference.COUNT_LATER_SENSORS` fall back to false, build the item unticked, or leave either setting out of `TrainControlUI.applyRunSettings`, and this fails.
     */
    @Test
    public void testTheItemIsOnAtFirstAndReachesTheRailway() throws Exception
    {
        try (Staged staged = new Staged(null))
        {
            JMenu menu = (JMenu) Reflect.get(TrainControlUI.class, staged.ui, "autonomyToolbarMenu");
            JCheckBoxMenuItem item = staged.item();

            assertEquals(Components.onTheEventThread(() -> menu.getPopupMenu().getComponentIndex(item)),
                Components.onTheEventThread(() -> menu.getPopupMenu().getComponentIndex(
                    (java.awt.Component) Reflect.get(TrainControlUI.class, staged.ui,
                        "enhancedPathValidationMenuItemCheckbox")) + 1), "the item is not under Path Integrity Validation");
            assertTrue(item.isSelected(), "the item is not ticked on a first start");
            assertTrue(Layout.COUNT_LATER_SENSORS, "the railway does not count later sensors on a first start");

            staged.tick(false);

            assertFalse(Layout.COUNT_LATER_SENSORS, "unticked, the railway still counts later sensors");
            assertFalse(Preference.COUNT_LATER_SENSORS.flag(), "unticked, it was not stored");

            JCheckBoxMenuItem validation = staged.validation();

            staged.tick(validation, false);

            assertFalse(Layout.PATH_INTEGRITY_VALIDATION, "unticked, the railway still checks its switches");
            assertFalse(Preference.PATH_VALIDATION.flag(), "unticked, Path Integrity Validation was not stored");
            assertFalse(Layout.COUNT_LATER_SENSORS, "Path Integrity Validation's click changed the other setting");

            staged.tick(true);

            assertTrue(Layout.COUNT_LATER_SENSORS, "ticked, the item did not reach the railway");
            assertFalse(Layout.PATH_INTEGRITY_VALIDATION, "Skip Missed Sensors' click changed the other setting");

            staged.tick(validation, true);

            assertTrue(Layout.PATH_INTEGRITY_VALIDATION, "ticked, the railway does not check its switches");
        }
    }

    /**
     * A choice stored by 3.1.8, off or on, is kept: the item shows it and the railway follows it from the start, as it does
     * Path Integrity Validation's (FR-373).
     *
     * MUTATION: change the key, or leave either setting out of `TrainControlUI.applyRunSettings`, and this fails.
     */
    @Test
    public void testAChoiceStoredBefore319IsKept() throws Exception
    {
        String validationWas = Preference.node().get(Preference.PATH_VALIDATION.key, null);

        try
        {
            for (boolean chosen : new boolean[] {false, true})
            {
                Preference.node().putBoolean(Preference.PATH_VALIDATION.key, !chosen);

                try (Staged staged = new Staged(chosen))
                {
                    assertEquals(staged.item().isSelected(), chosen, "the item does not show the choice stored");
                    assertEquals(Layout.COUNT_LATER_SENSORS, chosen, "the choice stored did not reach the railway");
                    assertEquals(staged.validation().isSelected(), !chosen, "Path Integrity Validation does not show its choice");
                    assertEquals(Layout.PATH_INTEGRITY_VALIDATION, !chosen, "Path Integrity Validation's did not reach the railway");
                }
            }
        }
        finally
        {
            Prefs.putBack(Preference.PATH_VALIDATION.key, validationWas);
        }
    }

    /**
     * On: the run waiting for its next sensor, a click on a later sensor on its route moves the train up to it, and a
     * click on the destination's sensor brings it in.
     *
     * MUTATION: look at no sensor ahead whatever the option says, and the train stays where it was.
     */
    @Test
    public void testOnAClickOnALaterSensorMovesTheTrain() throws Exception
    {
        try (Staged staged = new Staged(true))
        {
            Point later = staged.laterSensor();

            staged.click(later.getS88());

            assertTrue(Components.waitFor(() -> staged.reached().contains(later), 5000), "a click on " + later.getName()
                + "'s sensor did not move the train up to it: " + staged.reached());

            staged.click(staged.path.get(staged.path.size() - 1).getEnd().getS88());

            staged.run.join(10000);

            assertEquals(staged.arrived.get(), Boolean.TRUE, "a click on the destination's sensor did not bring the"
                + " train in");
        }
    }

    /**
     * Off: a click on a later sensor, or on the destination's, leaves the train waiting for its next one.  Only clicks on
     * the sensors one after another bring it in.
     *
     * MUTATION: look at the sensors ahead whatever the option says, and the train moves.
     */
    @Test
    public void testOffOnlyClicksOnOneSensorAfterAnotherBringTheTrainIn() throws Exception
    {
        try (Staged staged = new Staged(false))
        {
            List<Point> before = staged.reached();
            Point destination = staged.path.get(staged.path.size() - 1).getEnd();

            for (Point ahead : new Point[] {staged.laterSensor(), destination})
            {
                staged.click(ahead.getS88());

                assertFalse(Components.waitFor(() -> !staged.reached().equals(before), 1000), "with the option off a click"
                    + " on " + ahead.getName() + "'s sensor moved the train: " + staged.reached());
                assertNull(staged.arrived.get(), "with the option off a click on " + ahead.getName() + "'s sensor ended the run");

                // Clear again, as the next click on a square makes it
                staged.click(ahead.getS88());
            }

            int next = 0;

            while (!staged.waitingFor().equals(staged.path.get(next).getEnd().getS88())) next++;

            for (; next < staged.path.size(); next++)
            {
                Point point = staged.path.get(next).getEnd();

                if (!point.hasS88()) continue;

                assertTrue(Components.waitFor(() -> point.getS88().equals(staged.waitingFor()), 5000), "the run does not wait"
                    + " for " + point.getName() + "'s sensor next, but for " + staged.waitingFor());
                assertNull(staged.arrived.get(), "the run ended before " + point.getName() + "'s sensor was clicked");

                staged.click(point.getS88());
            }

            staged.run.join(10000);

            assertEquals(staged.arrived.get(), Boolean.TRUE, "clicks on its sensors one after another did not bring the"
                + " train in");
        }
    }

    /**
     * The frozen railway's window with MOVER sent from TopMainR2Inter to TopMainR1, simulated until it waits for its
     * second sensor, then held there; the option as 3.1.8 stored it, or, null, never chosen.
     */
    private static final class Staged implements AutoCloseable
    {
        final support.SandboxedWindow window = new support.SandboxedWindow();
        MarklinControlStation model;
        TrainControlUI ui;
        Layout layout;
        Locomotive mover;
        List<Edge> path;
        Map<?, ?> pending;
        Thread run;
        final AtomicReference<Boolean> arrived = new AtomicReference<>();
        Integer lengthWas;
        final boolean countingWas = Layout.COUNT_LATER_SENSORS, validatingWas = Layout.PATH_INTEGRITY_VALIDATION;
        final String storedWas = Preference.node().get(Preference.COUNT_LATER_SENSORS.key, null);
        final String validationWas = Preference.node().get(Preference.PATH_VALIDATION.key, null);

        Staged(Boolean chosen) throws Exception
        {
            Prefs.putBack("CountLaterSensors" + Conversion.getFolderHash(10), chosen == null ? null : chosen.toString());

            try
            {
                support.LayoutSandbox railway = window.hold(
                    support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot")));

                railway.simulated();
                railway.withNoTrains().standing(
                    new org.traincontrol.automationui.TileGraph.TileKey("1 - Main", 0, 11), MOVER, "E", "N");

                model = support.TestStation.simulatedWithWindowInDebug();
                model.setNetworkCommState(false);
                ui = window.hold((TrainControlUI) model.getGUI());

                Components.drain(4);

                AutonomySession session = ui.getAutonomySession();

                if (session == null) throw new AssertionError("no autonomy setup on this railway");

                model.parseAuto(session.buildConfiguration());

                layout = model.getAutoLayout();

                mover = model.getLocByName(MOVER);
                lengthWas = mover.getTrainLength();

                // A claim about sensors keeps the length rule out: his train cannot stop at TopMainR1.
                mover.setTrainLength(0);

                path = layout.getPossiblePaths(mover, false).stream()
                    .filter(p -> "TopMainR1".equals(p.get(p.size() - 1).getEnd().getName()))
                    .max(java.util.Comparator.comparingInt(List::size)).orElse(null);

                assertTrue(path != null && path.size() >= 3, "precondition: " + MOVER + " has no route of three legs to"
                    + " TopMainR1: " + path);

                run = new Thread(() -> arrived.set(layout.executePath(path, mover, 30, null)), "later sensor run");
                run.setDaemon(true);
                run.start();

                pending = (Map<?, ?>) Reflect.get(Layout.class, layout, "locomotivePendingS88");

                String startedAt = layout.getLatestMilestoneS88(mover);

                assertTrue(Components.waitFor(() -> pending.get(mover) != null && !pending.get(mover).equals(startedAt),
                    30000), "precondition: the run never waited for a sensor");

                // Held at its next sensor: nothing answers for the sensors from here but the clicks.  The one being
                // waited for was announced already, so the run moves on to the next.
                Reflect.set(Layout.class, layout, "simulate", false);

                Object first = pending.get(mover);

                assertTrue(Components.waitFor(() -> pending.get(mover) != null && !pending.get(mover).equals(first), 10000),
                    "precondition: the run never waited for its second sensor");

                assertTrue(layout.getActiveLocomotives().containsKey(mover), "precondition: the run is not under way");

                ui.updateVisiblePoints();
                Components.drain(4);

                // A later sensor counts once it was seen clear for FEEDBACK_DURATION_THRESHOLD, which a click must not outrun (OB-731)
                Thread.sleep(800);
            }
            catch (Exception | Error failed)
            {
                close();

                throw failed;
            }
        }

        JCheckBoxMenuItem item() throws Exception
        {
            JMenu menu = (JMenu) Reflect.get(TrainControlUI.class, ui, "autonomyToolbarMenu");

            return (JCheckBoxMenuItem) Components.onTheEventThread(() ->
                Menus.find(menu, I18n.t("autolayout.ui.tabAutonomyCountLaterSensors")));
        }

        JCheckBoxMenuItem validation() throws Exception
        {
            return (JCheckBoxMenuItem) Reflect.get(TrainControlUI.class, ui, "enhancedPathValidationMenuItemCheckbox");
        }

        void tick(boolean on) throws Exception
        {
            tick(item(), on);
        }

        /** Ticks or unticks an item as a click does. */
        void tick(JCheckBoxMenuItem item, boolean on) throws Exception
        {
            Components.run(() ->
            {
                item.setSelected(!on);
                item.doClick(0);
            });
        }

        /** A sensor on the route past the one the run waits for, with no turn before it, short of the destination. */
        Point laterSensor() throws Exception
        {
            String waiting = waitingFor();
            boolean past = false;

            for (int i = 0; i < path.size() - 1; i++)
            {
                Point p = path.get(i).getEnd();

                if (past && p.getS88() != null && !p.getS88().equals(waiting)) return p;

                if (p.isReversing()) break;

                past |= waiting != null && waiting.equals(p.getS88());
            }

            throw new org.testng.SkipException("precondition: no sensor between the run's next sensor and its destination"
                + " without a turn first");
        }

        /** The sensor the run waits for. */
        String waitingFor()
        {
            return (String) pending.get(mover);
        }

        List<Point> reached()
        {
            List<Point> milestones = layout.getReachedMilestones(mover);

            return milestones == null ? new ArrayList<>() : new ArrayList<>(milestones);
        }

        /** Clicks the diagram's square for this sensor, as a user does. */
        void click(String s88) throws Exception
        {
            LayoutLabel square = Components.onTheEventThread(() -> Components.find(ui, LayoutLabel.class,
                each -> each.getComponent() != null && each.getComponent().isFeedback()
                    && each.getComponent().getFeedback() != null && s88.equals(each.getComponent().getFeedback().getName())));

            assertNotNull(square, "precondition: the diagram has no square for sensor " + s88);

            support.Mouse.click(square);
            Components.drain(4);
        }

        @Override
        public void close() throws Exception
        {
            Layout.COUNT_LATER_SENSORS = countingWas;
            Layout.PATH_INTEGRITY_VALIDATION = validatingWas;

            Prefs.putBack(Preference.COUNT_LATER_SENSORS.key, storedWas);

            Prefs.putBack(Preference.PATH_VALIDATION.key, validationWas);

            if (run != null) run.interrupt();

            if (mover != null) mover.setTrainLength(lengthWas);

            if (model != null) model.stop();

            window.close();
        }
    }
}
