package ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.SwingUtilities;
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
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Components;
import support.Reflect;

/**
 * Preferences &gt; Autonomy &gt; Count Trains at the Next Sensor Reached (FR-320), asked of the real window on the frozen
 * railway: off at first, and with it on a click on a later sensor of a run's route on the diagram (the s88 click a user
 * makes) moves the train up to it and a click on its destination's sensor brings it in; with it off the click does not.
 */
public class testALaterSensorClickedOnTheDiagram
{
    /** The train the run is staged with, from TopMainR2Inter to TopMainR1. */
    private static final String MOVER = "2-8-4 3505 SP";

    /**
     * The item sits under Path Integrity Validation, unticked on a first start, and its tick reaches the railway.
     *
     * MUTATION: build the item ticked, or leave `Layout.COUNT_LATER_SENSORS` unset by its click, and this fails.
     */
    @Test
    public void testTheItemIsOffAtFirstAndReachesTheRailway() throws Exception
    {
        try (Staged staged = new Staged(false))
        {
            JMenu menu = (JMenu) Reflect.get(TrainControlUI.class, staged.ui, "autonomyToolbarMenu");
            JCheckBoxMenuItem item = staged.item();

            assertEquals(Components.onTheEventThread(() -> menu.getPopupMenu().getComponentIndex(item)),
                Components.onTheEventThread(() -> menu.getPopupMenu().getComponentIndex(
                    (java.awt.Component) Reflect.get(TrainControlUI.class, staged.ui,
                        "enhancedPathValidationMenuItemCheckbox")) + 1), "the item is not under Path Integrity Validation");
            assertFalse(item.isSelected(), "the item is ticked on a first start");
            assertFalse(Layout.COUNT_LATER_SENSORS, "the railway counts later sensors on a first start");

            staged.tick(true);

            assertTrue(Layout.COUNT_LATER_SENSORS, "ticked, the item did not reach the railway");
            assertTrue(Preference.node().getBoolean(Preference.COUNT_LATER_SENSORS.key, false), "ticked, it was not stored");

            staged.tick(false);

            assertFalse(Layout.COUNT_LATER_SENSORS, "unticked, the railway still counts later sensors");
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
     * Off: the same click leaves the train waiting for its next sensor.
     *
     * MUTATION: look at the sensors ahead whatever the option says, and the train moves.
     */
    @Test
    public void testOffAClickOnALaterSensorLeavesTheTrain() throws Exception
    {
        try (Staged staged = new Staged(false))
        {
            Point later = staged.laterSensor();
            List<Point> before = staged.reached();

            staged.click(later.getS88());

            assertFalse(Components.waitFor(() -> !staged.reached().equals(before), 1000), "with the option off a click on "
                + later.getName() + "'s sensor moved the train: " + staged.reached());
        }
    }

    /**
     * The frozen railway's window with MOVER sent from TopMainR2Inter to TopMainR1, simulated until it waits for its
     * second sensor, then held there; the option ticked through its item or left as a first start has it.
     */
    private static final class Staged implements AutoCloseable
    {
        support.LayoutSandbox sandbox;
        MarklinControlStation model;
        TrainControlUI ui;
        Layout layout;
        Locomotive mover;
        List<Edge> path;
        Thread run;
        final AtomicReference<Boolean> arrived = new AtomicReference<>();
        Integer lengthWas;
        final boolean countingWas = Layout.COUNT_LATER_SENSORS;
        final String storedWas = Preference.node().get(Preference.COUNT_LATER_SENSORS.key, null);

        Staged(boolean on) throws Exception
        {
            try
            {
                sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

                sandbox.simulated();
                sandbox.withNoTrains().standing(
                    new org.traincontrol.automationui.TileGraph.TileKey("1 - Main", 0, 11), MOVER, "E", "N");

                model = support.TestStation.simulatedWithWindowInDebug();
                model.setNetworkCommState(false);

                ui = (TrainControlUI) model.getGUI();

                assertNotNull(ui, "there is no window");

                Components.drain(4);

                AutonomySession session = ui.getAutonomySession();

                if (session == null) throw new AssertionError("no autonomy setup on this railway");

                model.parseAuto(session.buildConfiguration());

                layout = model.getAutoLayout();

                if (on) tick(true);

                mover = model.getLocByName(MOVER);
                lengthWas = mover.getTrainLength();

                // A claim about sensors keeps the length rule out: his train cannot stop at TopMainR1.
                mover.setTrainLength(0);

                for (List<Edge> candidate : layout.getPossiblePaths(mover, false))
                {
                    if (!"TopMainR1".equals(candidate.get(candidate.size() - 1).getEnd().getName())) continue;

                    if (candidate.size() >= 3 && (path == null || candidate.size() > path.size())) path = candidate;
                }

                assertNotNull(path, "precondition: " + MOVER + " has no route of three legs to TopMainR1");

                run = new Thread(() -> arrived.set(layout.executePath(path, mover, 30, null)), "later sensor run");
                run.setDaemon(true);
                run.start();

                Map<?, ?> pending = (Map<?, ?>) Reflect.get(Layout.class, layout, "locomotivePendingS88");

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
                Components.itemNamed(menu, I18n.t("autolayout.ui.tabAutonomyCountLaterSensors")));
        }

        /** Ticks or unticks the item as a click does. */
        void tick(boolean on) throws Exception
        {
            JCheckBoxMenuItem item = item();

            Components.onTheEventThread(() ->
            {
                item.setSelected(!on);
                item.doClick(0);

                return null;
            });
        }

        /** A sensor on the route past the one the run waits for, with no turn before it, short of the destination. */
        Point laterSensor() throws Exception
        {
            String waiting = (String) ((Map<?, ?>) Reflect.get(Layout.class, layout, "locomotivePendingS88")).get(mover);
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

            if (storedWas == null) Preference.node().remove(Preference.COUNT_LATER_SENSORS.key);
            else Preference.node().put(Preference.COUNT_LATER_SENSORS.key, storedWas);

            if (run != null) run.interrupt();

            if (mover != null) mover.setTrainLength(lengthWas);

            if (model != null) model.stop();

            if (ui != null)
            {
                final TrainControlUI closing = ui;

                SwingUtilities.invokeAndWait(() -> closing.dispose());
            }

            if (sandbox != null) sandbox.close();
        }
    }
}
