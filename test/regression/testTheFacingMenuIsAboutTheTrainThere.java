package regression;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Logger;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.util.I18n;
import support.AutonomyPanel;
import support.Components;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.LogTap;
import support.Menus;
import support.Reflect;
import support.Settle;
import support.StandingTrain;
import support.Trips;

/**
 * After a run, the Facing menu is about the train the railway has on the square, and turns that one.
 *
 * After a run the setup still names each square's pre-run occupant (behaviour/editing-while-running.md 6a), and the
 * menu took its train from the setup: with P placed in the setup and T standing there on the railway, a click moved P,
 * found on no copy of the square, so T was not turned and the correction was dropped silently.  `flipFacing` is keyed
 * on the railway's train, and this menu was not.
 *
 * Asked through the real door: the editor's right-click menu, whose Change Direction both surfaces serve
 * (`AutonomyEditorPanel.addFacingItems`), clicked.
 *
 * MUTATION: move the setup's train on a click, and the turn claim fails.
 *
 * @author Adam
 */
public class testTheFacingMenuIsAboutTheTrainThere extends FrozenWindowTest
{
    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.window("live-snapshot"), "no autonomy configuration on the snapshot");

        loadTheConfiguration();
    }

    /** The setup as it opened, the railway built from it, and no editor of the claim before. */
    @BeforeMethod
    public void putTheSetupBack() throws Exception
    {
        FrozenEditor.dispose(editor);

        editor = null;

        frozen.putBack();
    }

    /**
     * The setup has P on a square where two facings can be chosen; the railway has T there instead.  The menu names T,
     * and choosing the other facing stands T on the copy facing that way, leaving P's record alone.
     */
    @Test
    public void testAfterARunTheMenuTurnsTheTrainTheRailwayHasThere() throws Exception
    {
        final Layout running = model.getAutoLayout();

        final Point copy = aPlacedTrainWithTwoFacings(running);
        final TileKey square = session.getStationIndex().squareOf(copy);

        final String inTheSetup = copy.getCurrentLocomotive().getName();
        final String onTheRailway = StandingTrain.standingNowhere(model, session);

        // After a run: the railway has T where the setup still has P.
        final Side recordedWas = session.trains().getFacing(square);

        running.moveLocomotive(null, copy.getName(), false);

        assertTrue(running.moveLocomotive(onTheRailway, copy.getName(), false), "precondition: could not stand "
            + onTheRailway + " on " + copy.getName());

        final Side facingWas = session.trains().facingOnTheRailway(square, running);

        final Side turnTo = session.trains().facingChoices(square).stream().filter(side -> side != facingWas).findFirst()
            .orElse(null);

        assertNotNull(turnTo, "precondition: no other facing to choose at " + square);

        final JPopupMenu menu = AutonomyPanel.menuOn(openTheEditorOn(square), square);

        assertNotNull(menu, "no menu for " + onTheRailway + ", standing at " + square + " on the railway");

        // The label reads the railway's train: "now facing" its facing, which is the one a click turns from.
        String label = I18n.f("autosetup.ui.menuChangeDirection", AutonomyEditorPanel.menuSide(facingWas.name()));

        JMenuItem choice = Menus.find(menu, label);

        assertNotNull(choice, "the menu at " + square + " has no " + label + " for " + onTheRailway + ", the train"
            + " the railway has there while the setup has " + inTheSetup + " (TDY4-C5): " + Menus.texts(menu));

        Components.run(choice::doClick);

        Components.drain(8);

        Point where = model.getAutoLayout().getLocomotiveLocation(model.getLocByName(onTheRailway));

        assertNotNull(where, onTheRailway + " is standing nowhere after the menu turned it");

        assertEquals(session.getStationIndex().facingsAt(square).get(where.getName()), turnTo, "choosing " + turnTo
            + " in the Facing menu did not turn " + onTheRailway + ", the train the railway has at " + square
            + " - it stands on " + where.getName() + " (TDY4-C5)");

        assertEquals(session.trains().getFacing(square), recordedWas, "turning " + onTheRailway + " rewrote the facing the"
            + " setup records for " + inTheSetup + ", a train the railway does not have there");
    }

    /**
     * Where a train stands that the setup and the railway agree on, on a square with exactly two facings: Change
     * Direction is then one click to the other (FR-181).
     */
    private static Point aPlacedTrainWithTwoFacings(Layout running)
    {
        for (Point point : running.getPoints())
        {
            Locomotive standing = point.getCurrentLocomotive();
            TileKey square = standing == null ? null : session.getStationIndex().squareOf(point);

            if (square == null || model.getLayout(square.getPage()) == null) continue;

            if (standing.getName().equals(session.trains().getLocomotiveNameAt(square))
                && session.trains().facingChoices(square).size() == 2) return point;
        }

        throw new AssertionError("no placed train on the snapshot stands where two facings can be chosen");
    }

    /** The autonomy editor on this square's page; the next claim closes it. */
    private static AutonomyEditorPanel openTheEditorOn(TileKey square) throws Exception
    {
        editor = frozen.render(model.getLayout(square.getPage()), true);

        Components.drain(8);

        return AutonomyPanel.in(editor);
    }

    /**
     * A train standing on a square no track leads out of gets Change Direction grayed, with the reason in its tooltip,
     * rather than no item (OB-347).
     *
     * MUTATION: return null for no facing again, and this fails.
     */
    @Test
    public void testWithNoWayOutTheMenuIsGreyedNotHidden() throws Exception
    {
        final TileKey square = aSquareWithNoFacingToChoose();

        final String named = StandingTrain.standingNowhere(model, session);

        session.trains().placeLocomotive(square, named);

        assertEquals(session.trains().getLocomotiveNameAt(square), named, "precondition: " + named + " was not placed on "
            + square);

        final AutonomyEditorPanel panel = openTheEditorOn(square);
        final JPopupMenu menu = new JPopupMenu();

        Components.run(() -> panel.addFacingItems(menu, square));

        assertTrue(menu.getComponentCount() > 0, "Change Direction is hidden for " + named + " on " + square
            + ", which no track leads out of - Adam: \"rather than hiding it, grey it out\" (OB-347)");

        JMenuItem change = (JMenuItem) menu.getComponent(0);

        assertTrue(change.getText().startsWith(I18n.t("autosetup.ui.menuChangeDirectionUnknown")), "the first item"
            + " about " + named + " is not Change Direction: " + change.getText());

        assertFalse(change.isEnabled(), "Change Direction on a square with no way out is not greyed (OB-347)");

        assertTrue(change.getToolTipText() != null && change.getToolTipText().contains(
            I18n.t("autosetup.ui.hintFacingNoWayOut").substring(0, 20)), "the greyed item does not say why: "
            + change.getToolTipText());
    }

    /**
     * A square the railway has no copy of, a station where there is one: every square the snapshot builds has a copy
     * facing some way, and nothing leads out of a square that was not built.
     */
    private static TileKey aSquareWithNoFacingToChoose()
    {
        TileKey square = null;

        for (TileKey tile : session.getGraph().getTiles().keySet())
        {
            if (model.getLayout(tile.getPage()) == null || !session.trains().facingChoices(tile).isEmpty()) continue;

            if (!session.getStationIndex().pointNamesAt(tile).isEmpty()) continue;

            square = tile;

            if (session.getStore().isStation(tile)) break;
        }

        assertNotNull(square, "precondition: every square of the snapshot has a facing to choose, so there is no"
            + " square to stand a train on that nothing leads out of");

        return square;
    }

    /**
     * On its way to a square it may turn at, without turning, a train's label already faces the way it will stand
     * (OB-314): the label reads the facing of the copy the train holds, not the copy the path ends on.  The sensors are
     * played by hand so nothing arrives before the label is read.
     *
     * MUTATION: let the reading take the copy the path ends on again, and this fails.
     */
    @Test
    public void testOnItsWayTheLabelFacesTheWayItWillStand() throws Exception
    {
        try (Trip trip = new Trip(false))
        {
            trip.setOff();

            assertTrue(trip.isMoving(), "precondition: the train never set off - " + trip);

            assertTrue(trip.railway.getActiveLocomotives().containsKey(trip.train), "precondition: the train arrived before"
                + " the label could be read");

            // On its way: what the label reads
            Side shown = session.trains().facingOnTheRailway(trip.square, trip.railway);

            assertEquals(shown, trip.facingOf(trip.plain), "on its way to " + trip.square + " with KEEP DIRECTION, the label"
                + " read " + shown + " - the turning copy's facing - where the train will stand facing "
                + trip.facingOf(trip.plain) + " (OB-314)");
        }
    }

    /**
     * While its route is set, before it sets off, a train's label already faces the way it will stand: the answer is
     * kept with the claim, not written only at the hand-over (OB-314).  The dispatch is held at its hand-over by
     * holding the journeys' map's monitor; the label is read on another thread with a time limit, so a reading that
     * waits for the hand-over fails rather than hangs.
     *
     * MUTATION: keep the answer only from the hand-over again, and this fails.
     */
    @Test
    public void testWhileItsRouteIsSetTheLabelFacesTheWayItWillStand() throws Exception
    {
        try (Trip trip = new Trip(false))
        {
            final Object journeys = Reflect.get(Layout.class, trip.railway, "activeLocomotives");

            final Side[] shown = new Side[1];

            synchronized (journeys)
            {
                trip.dispatch();

                Settle.until(() -> !trip.run.isAlive() || trip.isAtTheHandOver(), 15000);

                assertTrue(trip.isAtTheHandOver(), "precondition: the dispatch never reached its hand-over with its"
                    + " claim taken - " + trip);

                Thread reading = new Thread(() -> shown[0] = session.trains().facingOnTheRailway(trip.square, trip.railway));

                reading.setDaemon(true);

                reading.start();

                reading.join(5000);

                assertFalse(reading.isAlive(), "reading the label waited for the hand-over");
            }

            assertEquals(shown[0], trip.facingOf(trip.plain), "while its route to " + trip.square + " was set, with KEEP"
                + " DIRECTION, the label read " + shown[0] + " - the turning copy's facing - where the train will stand facing "
                + trip.facingOf(trip.plain) + " (RSA30-C3)");
        }
    }

    /**
     * A train flipped on its way to a square it may turn at, without turning, is turned from the way it will stand
     * there (OB-372), as its label reads it (OB-314).  `flipFacing` is asked directly, since its one caller,
     * `followTheTurn`, declines while a train holds a path; the approach is a square with no second facing, so the flip
     * cannot act there.
     *
     * MUTATION: let `flipFacing` read the facing of the copy the path ends on again, and this fails.
     */
    @Test
    public void testAFlipOnItsWayTurnsTheWayItWillStand() throws Exception
    {
        try (Trip trip = new Trip(true))
        {
            trip.setOff();

            assertTrue(trip.isMoving() && trip.railway.getActiveLocomotives().containsKey(trip.train), "precondition: the train"
                + " is not on its way - " + trip);

            TileKey flipped = Components.onTheEventThread(() -> session.trains().flipFacing(trip.train.getName(), trip.railway));

            Side written = session.trains().getFacing(trip.square);

            assertEquals(flipped, trip.square, "precondition: the flip did not act on " + trip.square);

            assertEquals(written, trip.facingOf(trip.turning), "flipped on its way to " + trip.square + " with KEEP DIRECTION, "
                + trip.train.getName() + " was recorded facing " + written + " - the way it will stand there anyway, on the"
                + " plain copy facing " + trip.facingOf(trip.plain) + " (OB-372)");
        }
    }

    /**
     * A new train on its way from a station to a square it may turn at, told to keep its direction: sent to the square's
     * turning copy, it will stand on the plain one.  The railway simulates, so the switches of its route confirm without a
     * Central Station, and the sensors are played by hand, so the train arrives when the trip is closed.
     */
    private static final class Trip implements AutoCloseable
    {
        final Layout railway = model.getAutoLayout();
        final Locomotive train = model.newMM2Locomotive("OB-314 trip", 2399);

        private final boolean simulating = railway.isSimulate();

        /** What the railway says, for a dispatch that does not go. */
        private final List<String> said = Collections.synchronizedList(new ArrayList<>());
        private final Handler listening = LogTap.everyMessageInto(said);

        TileKey square;
        Point turning;
        Point plain;
        Point approach;

        Thread run;
        private volatile Boolean went;

        /** Stands the train on the approach; with `twoFacings` the square offers two facings and the approach's not two. */
        Trip(boolean twoFacings) throws Exception
        {
            findTheWay(twoFacings);

            Logger.getLogger("").addHandler(listening);

            railway.setSimulate(true);

            model.setFeedbackState(approach.getS88(), true);
            model.setFeedbackState(turning.getS88(), false);
            model.setFeedbackState(plain.getS88(), false);

            assertTrue(railway.moveLocomotive(train.getName(), approach.getName(), false), "precondition: could not stand "
                + train.getName() + " on " + approach.getName());
        }

        /** A free turning copy and a free plain copy of one square, facing different ways, and a free station leading to both. */
        private void findTheWay(boolean twoFacings)
        {
            for (TileKey tile : session.getReducer().getPoints().keySet())
            {
                if (twoFacings && session.trains().facingChoices(tile).size() != 2) continue;

                square = tile;

                for (Point to : freeCopies(true))
                {
                    for (Point beside : freeCopies(false))
                    {
                        if (facingOf(to) == null || facingOf(beside) == null || facingOf(to) == facingOf(beside)) continue;

                        turning = to;
                        plain = beside;
                        approach = aFreeStationLeadingToBoth(twoFacings);

                        if (approach != null) return;
                    }
                }
            }

            throw new AssertionError("the snapshot has no free " + (twoFacings ? "two-facing " : "") + "may-turn square with an"
                + " approach to both copies" + (twoFacings ? " from a square with one facing" : ""));
        }

        /** The square's copies with no train on them: those that turn a train, or the others. */
        private List<Point> freeCopies(boolean thatTurn)
        {
            List<Point> free = new ArrayList<>();

            for (String name : session.getStationIndex().pointNamesAt(square))
            {
                Point copy = railway.getPoint(name);

                if (copy != null && copy.getCurrentLocomotive() == null
                    && (copy.isTerminus() || copy.isReversing()) == thatTurn) free.add(copy);
            }

            return free;
        }

        private Point aFreeStationLeadingToBoth(boolean withoutTwoFacings)
        {
            for (Point from : railway.getPoints())
            {
                if (from.getCurrentLocomotive() != null || from.isSamePlaceAs(turning) || !from.isDestination()) continue;

                if (railway.getEdge(from.getName(), turning.getName()) == null
                    || railway.getEdge(from.getName(), plain.getName()) == null) continue;

                TileKey at = session.getStationIndex().squareOf(from.getName());

                if (!withoutTwoFacings || at != null && session.trains().facingChoices(at).size() != 2) return from;
            }

            return null;
        }

        /** The way a train on this copy of the square faces. */
        Side facingOf(Point copy)
        {
            return session.getStationIndex().facingsAt(square).get(copy.getName());
        }

        /** Sends the train to the turning copy. */
        void dispatch()
        {
            final List<Edge> path = Collections.singletonList(railway.getEdge(approach.getName(), turning.getName()));

            run = new Thread(() -> went = railway.journeys().executePath(path, train, 20, null,
                Trips.answering(false, turning)));

            run.setDaemon(true);

            run.start();
        }

        /** Sends the train, and waits until it moves or the dispatch ended. */
        void setOff()
        {
            dispatch();

            Settle.until(() -> isMoving() || !run.isAlive(), 15000);
        }

        boolean isMoving()
        {
            return railway.isRunning() && train.getSpeed() > 0;
        }

        /** The dispatch waits at its hand-over: its claim taken, and blocked entering the hand-over's monitor. */
        boolean isAtTheHandOver()
        {
            if (run.getState() != Thread.State.BLOCKED || !holdsItsClaim()) return false;

            StackTraceElement[] stack = run.getStackTrace();

            return stack.length > 0 && "executePathInternal".equals(stack[0].getMethodName());
        }

        private boolean holdsItsClaim()
        {
            try
            {
                return Trips.all(railway).containsKey(train);
            }
            catch (ReflectiveOperationException e)
            {
                throw new AssertionError(e);
            }
        }

        /** Where the trip is, for a precondition that fails. */
        @Override
        public String toString()
        {
            return train.getName() + " from " + approach.getName() + " to " + turning.getName() + ": the dispatch "
                + (run == null ? "not made" : run.getState() + " and returned " + went) + ", its claim " + holdsItsClaim()
                + ", the railway valid " + railway.isValid() + " and current " + railway.isCurrentLayout() + ", the train at its start "
                + train.equals(approach.getCurrentLocomotive()) + "; the railway said " + said;
        }

        /** Lets the train arrive, then deletes it and puts the sensors and the simulation back. */
        @Override
        public void close() throws Exception
        {
            model.setFeedbackState(turning.getS88(), true);
            model.setFeedbackState(approach.getS88(), false);

            Settle.until(() -> run == null || !run.isAlive(), 30000);

            for (Point point : new Point[] {turning, plain, approach}) railway.moveLocomotive(null, point.getName(), false);

            model.setFeedbackState(turning.getS88(), false);

            railway.setSimulate(simulating);

            model.deleteLoc(train.getName());

            Logger.getLogger("").removeHandler(listening);
        }
    }
}
