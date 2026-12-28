package org.traincontrol.gui.autonomy;

import java.awt.event.KeyEvent;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.swing.JOptionPane;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.Locomotive;
import org.traincontrol.util.I18n;

/** The diagram's keyboard gestures: cutting, pasting and clearing a train on a square, and writing its turns. */
public final class DiagramTrainKeys
{
    /** What the keys ask of the main window (FR-259). */
    public interface Main extends TailCrossedPrompt.Main, org.traincontrol.gui.util.FeatureMain.WithSetup
    {
        void closeOpenMenu();
        String getActiveDiagramConfiguration();
        Locomotive getActiveLoc();
        boolean isPageExcludedFromAutonomy(String page);
        void noteIfTheSetupWasNotTidied(org.traincontrol.automationui.AutonomyCompanionStore.Reconciliation report);
        boolean overlayShown();
        void repaintAutoLocList(boolean external);
        Object shownPage();
        StationCaptionText stationCaptions();
        void updateVisiblePoints();
    }
    private final Main ui;

    /** What Control+X took off a square, for a Control+V (not the button clipboard), or null; event thread only. */
    private CutTrain held;

    /** A train taken off the railway and what only the railway could say of it; set and let go of whole. */
    static final class CutTrain
    {
        private final Locomotive train;

        /** The Point it stood on, or null; the paste walks from here (OB-270). */
        private final String from;

        /** Which way it pointed, or null (MT-368). */
        private final TilePorts.Side facing;

        CutTrain(Locomotive train, String from, TilePorts.Side facing)
        {
            this.train = train;
            this.from = from;
            this.facing = facing;
        }
    }

    /** Which side the train being placed came in by, decided before the drop, so a dismissed question changes nothing. */
    private String tailAtTheLanding;
    private java.util.List<org.traincontrol.automation.Edge> roadBeforeTheLanding;
    private String sideBeforeTheLanding;
    private TileGraph.TileKey squareBeforeTheLanding;

    /** Which way the train being placed will face on its landing square, worked out before the drag moves it. */
    private TilePorts.Side facingAtTheLanding;

    /** The operator's chosen facing; null where not asked, and the write then uses `facingAfterAPaste`. */
    private TilePorts.Side facingChosenAtTheLanding;

    /** Which way each locomotive was last seen running, by name; only a CHANGE relates it to the facing. */
    private final Map<String, Boolean> lastSeenDirection = new java.util.concurrent.ConcurrentHashMap<>();

    public DiagramTrainKeys(Main ui)
    {
        this.ui = ui;
    }

    /** The window's direction listener keeps it, by name. */
    public Map<String, Boolean> lastSeenDirection()
    {
        return lastSeenDirection;
    }

    /** Lets go of the cut train when it is `l`, a locomotive being deleted, so a paste cannot bring it back. */
    public void forgetCut(Locomotive l)
    {
        if (this.held != null && l.equals(this.held.train)) this.held = null;
    }

    /**
     * The station on a square, for a right-click on the track itself: only while the overlay is on and only for a
     * station.  There is no page-less overload: the main window's page says nothing about a popup.
     *
     * @param onPage the page the square is actually on
     * @return the station's square, or null when there is nothing there to act on
     */
    public TileGraph.TileKey autonomyStationAt(
        String onPage, int x, int y)
    {
        if (!ui.overlayShown()) return null;

        AutonomySession session = ui.getAutonomySession();

        if (session == null || ui.getActiveDiagramConfiguration() == null) return null;

        Object showing = onPage != null ? onPage : ui.shownPage();

        if (showing == null) return null;

        String page = showing.toString();

        if (ui.isPageExcludedFromAutonomy(page)) return null;

        TileGraph.TileKey tile = new TileGraph.TileKey(page, x, y);

        if (!session.getStore().isStation(tile)) return null;

        return tile;
    }

    /** True while `dropByPaste` runs the paste: it never asks, and an open editor is where it comes from. */
    private boolean dropping;

    /**
     * A train dragged in the autonomy editor lands as a Control+V of it would (FR-160): the same branch, with the train
     * as the clipboard, so facing, copy, tail and road come out as a paste leaves them.  Where a paste would ask (the
     * tail's side at a square trains may turn at, the heading, the sensors the tail crossed) the drag asks nothing and
     * takes the rule's own answer.
     *
     * @return whether the train now stands on that square in the setup
     */
    public boolean dropByPaste(Locomotive train, TileGraph.TileKey to)
    {
        CutTrain heldWas = this.held;
        TileGraph.TileKey hoveredWas = hoveredDiagramTile;

        this.held = new CutTrain(train, null, null);
        hoveredDiagramTile = to;
        dropping = true;

        TailCrossedPrompt.beQuiet(true);

        try
        {
            locomotiveGestureOnDiagram(KeyEvent.VK_V, true);
        }
        finally
        {
            TailCrossedPrompt.beQuiet(false);
            dropping = false;
            this.held = heldWas;
            hoveredDiagramTile = hoveredWas;
        }

        AutonomySession session = ui.getAutonomySession();

        return session != null && train.getName().equals(session.trains().getLocomotiveNameAt(to));
    }

    /** The diagram square under the pointer, or null: no cursor or selection exists, so this says what a key means. */
    private volatile TileGraph.TileKey hoveredDiagramTile;

    /** Sets the hovered square; page is null when the pointer has left the diagram. */
    public void setHoveredDiagramTile(String page, int x, int y)
    {
        hoveredDiagramTile = page == null || x < 0 || y < 0 ? null : new TileGraph.TileKey(page, x, y);
    }

    /**
     * Moves a locomotive between squares from the keyboard: Control+X takes it off the hovered square and remembers
     * it, Control+V puts one down (what Control+X last took, else the selected locomotive), Delete takes one off
     * without remembering.  Same keys as the locomotive buttons, told apart by the pointer.  Refused while autonomy is
     * busy.  True when this handled the key, so the caller must not also act on it.
     */
    public boolean locomotiveGestureOnDiagram(int keyCode, boolean controlPressed)
    {
        TileGraph.TileKey over = hoveredDiagramTile;

        // No square under the pointer, or no autonomy at all: the keys mean the buttons.
        if (over == null || !ui.getModel().hasAutoLayout()) return false;

        boolean cut = controlPressed && keyCode == KeyEvent.VK_X;
        boolean paste = controlPressed && keyCode == KeyEvent.VK_V;
        // Delete only: Backspace cycles the tabs, and this is asked first whenever the pointer rests on the diagram.
        boolean clear = !controlPressed && keyCode == KeyEvent.VK_DELETE;

        if (!cut && !paste && !clear) return false;

        // From here the key is ours: say why when refusing, as returning false would hand it to a locomotive button.
        // Not while an editor holds the setup (OB-076): its Cancel would revert and write back this placement.
        if (!dropping && ui.isLayoutEditorOpen())
        {
            ui.getModel().logf("layout.warnDiagramKeyWhileEditorOpen");

            return true;
        }

        // The square under the pointer, or the station its LABEL is about: pointing at the name is pointing at it.
        TileGraph.TileKey aimed = over;

        Point point = ui.stationCaptions().getAutonomyPointForTile(aimed);

        if (point == null)
        {
            AutonomySession session = ui.getAutonomySession();

            TileGraph.TileKey captioned = session == null ? null : session.captions().getCaptionTarget(over);

            if (captioned != null)
            {
                aimed = captioned;
                point = ui.stationCaptions().getAutonomyPointForTile(aimed);
            }
        }

        if (point == null)
        {
            // Autonomy does not know this square: worth saying over one the user believes is a station.
            ui.getModel().logf("layout.warnNoAutonomyPointHere", over.toString());

            return true;
        }

        if (paste) return place(this.held != null ? this.held.train : ui.getActiveLoc(), aimed, point, false);

        return takeOff(point, aimed, cut, false);
    }

    /** What Locomotive Settings' Save adds to the placement it is making (FR-366), else null; event thread only. */
    private Save saving;

    private static final class Save
    {
        /** The length the same Save writes, which the question about the tail goes by. */
        private final int length;
        private final BooleanSupplier write;
        private TailCrossedPrompt.Answer tail;
        private boolean moved;

        private Save(int length, BooleanSupplier write)
        {
            this.length = length;
            this.write = write;
        }
    }

    /**
     * Locomotive Settings' Save (FR-366): places the train as Control+V does, or takes it off as Delete does where `to` is
     * null.  Every question comes first, over the window whose door this is, and closing one changes nothing; then `write`
     * saves the other fields, and the train moves only if it could: with the address and members it has from now on.
     *
     * @return whether the train was moved
     */
    public boolean placeAtSave(Locomotive train, TileGraph.TileKey to, int length, BooleanSupplier write)
    {
        if (to == null)
        {
            if (!write.getAsBoolean()) return false;

            Point from = ui.getModel().getAutoLayout().getLocomotiveLocation(train);
            if (from != null) takeOff(from, ui.getAutonomySession().getStationIndex().squareOf(from), false, false);
            return ui.getModel().getAutoLayout().getLocomotiveLocation(train) == null;
        }

        final Save save = new Save(length, write);
        this.saving = save;

        try
        {
            place(train, to, ui.stationCaptions().getAutonomyPointForTile(to), false);
        }
        finally
        {
            this.saving = null;
        }

        return save.moved;
    }

    /** The diagram's one placement: Control+V, a drag, the right-click Place; `keepHeading` asks no facing (MT-581). */
    public boolean place(Locomotive placing, TileGraph.TileKey aimed, Point point, boolean keepHeading)
    {
        if (placing == null || ui.refuseWhileARunHoldsTheSetup(ui.frame())) return true;

        // A train is only ever placed at a station (OB-365): said before the facing and tail questions.
        AutonomySession onto = ui.getAutonomySession();

        if (onto == null || !onto.getStore().isStation(aimed))
        {
            // A dragged train is only offered a station, and never meets a dialog
            if (dropping) return true;

            JOptionPane.showMessageDialog(ui.dialogParent(), I18n.t("autolayout.ui.errorTrainOnlyAtStation"));

            return true;
        }

        // Asked of the square, not one copy: an empty square may hand back the dead-end copy while another can
        // depart.  A station no copy can leave is placed on all the same (OB-350).
        boolean anyWayOut = onto.canDepartFrom(ui.getModel().getAutoLayout(), aimed);

        if (keepHeading)
        {
            // Its heading, read before the move, onto the copy facing it where it can leave that way (OB-296), else the
            // first it can be sent on from; where none can leave, the build's (OB-350).  That copy's facing is recorded.
            Layout running = ui.getModel().getAutoLayout();
            Point kept = anyWayOut ? copyFacing(aimed, AutonomySession.facingAfterAPaste(placeableFacings(aimed),
                onto.facingOf(placing.getName(), running), null)) : onto.trains().copyWithNoFacing(aimed, running);

            point = kept != null ? kept : firstToSendFrom(aimed, point);
            this.facingAtTheLanding = anyWayOut ? onto.stations().facingsFor(aimed).get(point.getName()) : null;
        }
        else
        {
            // Where it would end up if it drove there, read before the move takes it off the walk's starting copy.
            this.facingAtTheLanding = ui.getAutonomySession() == null ? null
                : ui.getAutonomySession().facingByPath(ui.getModel() == null ? null
                    : ui.getModel().getAutoLayout(), placing.getName(), aimed);

            // A cut train keeps the heading it was cut with (MT-368): Control+X took it off the railway, so the walk
            // has nowhere to start.  Only where the landing can HOLD it (as `facingAfterAPaste`), only for the
            // clipboard's train, and only while it is off the railway: it stays held when another door puts it back,
            // so the condition is "the walk had nowhere to start".
            boolean stillLifted = ui.getModel() == null || ui.getModel().getAutoLayout() == null
                || ui.getModel().getAutoLayout().getLocomotiveLocation(placing) == null;
            CutTrain lifted = stillLifted && this.held != null && placing == this.held.train ? this.held : null;

            // Walked from the square it was cut from, first (OB-270): the cut heading is a compass heading, and a
            // route that loops round arrives the other way.  The cut heading stands only where no route reaches it.
            TilePorts.Side walkedFromTheCut =
                lifted != null && lifted.from != null && ui.getAutonomySession() != null && ui.getModel() != null
                ? ui.getAutonomySession().trains().facingByPathFrom(ui.getModel().getAutoLayout(), lifted.from, aimed) : null;

            if (walkedFromTheCut != null)
            {
                this.facingAtTheLanding = walkedFromTheCut;
            }
            else if (lifted != null && lifted.facing != null && ui.getAutonomySession() != null
                && ui.getAutonomySession().stations().facingsFor(aimed).containsValue(lifted.facing))
            {
                this.facingAtTheLanding = lifted.facing;
            }
        }

        // An open menu would lie over the question (OB-734)
        if (!dropping && ArrivalSidePrompt.wouldAsk(ui.getModel().getAutoLayout(), point, mayTurnHere(aimed),
            onto.stations().unbarredArrivalSides(aimed))) ui.closeOpenMenu();
        // Where its tail is, asked BEFORE anything moves: a dismissed prompt refuses the placement and leaves the
        // train on the clipboard, unlike the other two nulls `forPlacement` answers.
        this.tailAtTheLanding = ArrivalSidePrompt.forPlacement(
            ui.getModel() == null ? null : ui.getModel().getAutoLayout(), point,
            this.facingAtTheLanding == null ? null : this.facingAtTheLanding.name(),
        // The build's sides, which the model reads too (OB-182): the geometric answer names where the neighboring
        // POINT lies, and a reduced run turns corners.  `StandingTrains.entrySideOf` is what both writes and the walk read.
            mayTurnHere(aimed) && !dropping, ui.dialogParent(),
            ui.getAutonomySession() == null ? null : ui.getAutonomySession().stations().unbarredArrivalSides(aimed));

        if (!dropping && this.tailAtTheLanding == null && ArrivalSidePrompt.wouldAsk(
            ui.getModel() == null ? null : ui.getModel().getAutoLayout(), point,
            mayTurnHere(aimed), ui.getAutonomySession() == null
                ? null : ui.getAutonomySession().stations().unbarredArrivalSides(aimed)))
        {
            return true;
        }

        // A second question, the way it points (Adam: "If pasting at a 'may reverse' square, ask what direction
        // the train should face."): both headings are reachable there.  Asked before the move.
        this.facingChosenAtTheLanding = keepHeading ? this.facingAtTheLanding : null;

        if (mayTurnHere(aimed) && ui.getAutonomySession() != null)
        {
            java.util.Collection<TilePorts.Side> canHold = ui.getAutonomySession().stations().facingsFor(aimed).values();

            if (!dropping && !keepHeading && FacingPrompt.wouldAsk(canHold))
            {
                ui.closeOpenMenu();
                // Named as the square: a copy's name states a heading, which is what this asks.
                this.facingChosenAtTheLanding = FacingPrompt.forPlacement(
                    canHold, this.facingAtTheLanding, ui.getAutonomySession().stations().baseNameOf(point.getName()),
                    ui.dialogParent());

                if (this.facingChosenAtTheLanding == null) return true;
            }
        }

        // The train goes onto the copy that faces that way (MT-394): direction is which copy a train stands on.  Where
        // nobody was asked, the heading the rule arrives at (OB-270): `point` is any copy, so the train could stand on
        // the opposite-facing copy while the setup recorded the walk's heading.  The kept heading's is chosen above.
        Point facingThatWay = keepHeading ? null : this.facingChosenAtTheLanding != null
            ? copyFacing(aimed, this.facingChosenAtTheLanding) : !anyWayOut
            ? ui.getAutonomySession().trains().copyWithNoFacing(aimed, ui.getModel().getAutoLayout())
            : copyFacing(aimed, AutonomySession.facingAfterAPaste(placeableFacings(aimed), this.facingAtTheLanding, null));

        if (facingThatWay != null) point = facingThatWay;

        // The railway's answer decides here too: `isAutonomyBusy()` does not catch a target that is not a
        // destination, and the clipboard was cleared for a move that did not happen.  What the train had on the
        // railway, before this paste moves it: the tail question's keep-or-drop is decided from these.
        Point wasOn = null;

        for (Point each : ui.getModel().getAutoLayout().getPoints())
        {
            if (each.getCurrentLocomotive() == placing) wasOn = each;
        }

        this.roadBeforeTheLanding = wasOn == null ? null : wasOn.getArrivedAlong();
        this.sideBeforeTheLanding = wasOn == null ? null : wasOn.getArrivedFrom();
        this.squareBeforeTheLanding = wasOn == null || ui.getAutonomySession() == null
            || ui.getAutonomySession().getStationIndex() == null
            ? null : ui.getAutonomySession().getStationIndex().squareOf(wasOn);

        if (this.saving != null)
        {
            this.saving.tail = TailCrossedPrompt.askAfterPlacement(ui.getModel().getAutoLayout(), point, this.tailAtTheLanding,
                this.saving.length, placing.getName(), ui.dialogParent(), onto.stations()::baseNameOf, this.roadBeforeTheLanding);

            if (this.saving.tail.wasDismissed() || !this.saving.write.getAsBoolean()) return true;
        }

        if (!ui.getModel().getAutoLayout().moveLocomotive(placing.getName(), point.getName(), false, true))
        {
            // The clipboard still holds it, so the next square accepts the same paste.
            return true;
        }

        // Save lets go of the train it placed, and keeps another one that is cut
        if (this.saving != null)
        {
            this.saving.moved = true;
            forgetCut(placing);
        }
        else if (!keepHeading) this.held = null;

        return remembered(point, aimed, keepHeading);
    }

    /** The diagram's one take-off (FR-331); `cut` keeps the train for Control+V, `byMenu` shows what the save did. */
    public boolean takeOff(Point point, TileGraph.TileKey aimed, boolean cut, boolean byMenu)
    {
        if (ui.refuseWhileARunHoldsTheSetup(ui.frame())) return true;

        // Nothing for the key to take, as when it repeats: the train cut before stays the one Control+V puts down (OB-639)
        if (!byMenu && point.getCurrentLocomotive() == null) return true;

        if (!byMenu)
        {
            // Remembered before the move, which clears the square.  Its facing is read from the railway, which alone
            // knows where a run left the trains (MT-368).
            if (cut) this.held = new CutTrain(point.getCurrentLocomotive(), point.getName(),
                ui.getAutonomySession() == null ? null
                    : ui.getAutonomySession().facingOf(point.getCurrentLocomotive().getName(),
                        ui.getModel() == null ? null : ui.getModel().getAutoLayout()));
            // A Delete lets go of a cut train only where that one stands on the railway again (OB-842)
            else if (this.held != null && ui.getModel().getAutoLayout().getLocomotiveLocation(this.held.train) != null)
                this.held = null;

            // AND THE HEADING FROM THE LAST DRAG GOES WITH IT.  This branch clears a square rather than filling one, so
            // it leaves no heading behind, and a leftover value would be read as this placement's.
            this.facingAtTheLanding = null;
            this.tailAtTheLanding = null;
        }

        if (!ui.getModel().getAutoLayout().moveLocomotive(null, point.getName(), true)) return true;

        return remembered(point, aimed, byMenu);
    }

    /** Writes the square into the setup, saved, and redraws; `byMenu` shows what the save did, else it is logged. */
    private boolean remembered(Point point, TileGraph.TileKey aimed, boolean byMenu)
    {
        ui.closeOpenMenu();
        rememberPlacement(point, aimed, byMenu);

        ui.updateVisiblePoints();
        ui.repaintAutoLocList(false);

        return true;
    }

    /** The first copy of a square a train can leave and be sent on from, else one it can only leave, else `point`. */
    private Point firstToSendFrom(TileGraph.TileKey square, Point point)
    {
        Layout running = ui.getModel().getAutoLayout();
        Point stranded = null;
        Point any = null;

        for (String name : placeableFacings(square).keySet())
        {
            Point copy = running.getPoint(name);
            boolean sent = running.standingTrains().canReachAnyDestination(copy);

            if (sent && copy.isDestination()) return copy;

            if (stranded == null && !sent) stranded = copy;

            if (any == null) any = copy;
        }

        return stranded != null ? stranded : any != null ? any : point;
    }

    /**
     * Whether the operator marked this square as one trains may turn around at.  Asked of the setup, as `canReverse`
     * never reaches the running layout (the builder expresses it by splitting the square).
     *
     * @param tile the square
     * @return true when trains may turn there
     */
    private boolean mayTurnHere(TileGraph.TileKey tile)
    {
        return ui.getAutonomySession() != null && tile != null
            && ui.getAutonomySession().stations().isMayTurn(tile);
    }

    /** The copy of a square a train facing this way stands on, preferring one that does not turn it; null if none. */
    private Point copyFacing(
        TileGraph.TileKey square,
        TilePorts.Side facing)
    {
        if (square == null || facing == null || ui.getAutonomySession() == null
            || ui.getModel() == null || !ui.getModel().hasAutoLayout())
        {
            return null;
        }

        // The session's rule; it falls back to a copy no train arrives at where only that one faces that way (OB-284).
        return ui.getAutonomySession().trains().copyFacing(square, facing, ui.getModel().getAutoLayout());
    }

    /** Writes the turns made at destinations into the setup, keeping those it could not; null `session` writes none. */
    private void writeTheTurns(Layout built,
        AutonomySession session)
    {
        // Forgotten only once written, so a turn that never reached the graph is put back.
        Map<String, String> turnedRound = built.journeys().takeReversalsOnArrival();
        boolean wrote = false;
        final boolean unsaved = session != null && session.isDirty();

        try
        {
            if (session != null)
            {
                for (java.util.Iterator<Map.Entry<String, String>> pending
                    = turnedRound.entrySet().iterator(); pending.hasNext();)
                {
                    Map.Entry<String, String> turned = pending.next();

                    // The way it came in, not the setup's stored facing, which is stale now (a run moves trains
                    // and writes nothing back; OB-190).  A train turned around faces the way it came in.
                    if (session.trains().faceTheWayItCameIn(turned.getKey(),
                        built.getPoint(turned.getValue()), built) == null)
                    {
                        // Not written, so not forgotten; retrying is safe because the write is absolute.
                        continue;
                    }

                    pending.remove();

                    wrote = true;
                }

                // Saved with an editor open, as a followed turn is: the railway's, not the editor's work to ask about
                if (wrote && ui.isLayoutEditorOpen()) session.saveOrLog(unsaved, ui.getModel());
            }
        }
        finally
        {
            built.journeys().restoreReversalsOnArrival(turnedRound);
        }
    }

    /**
     * Writes the turns the railway owes into the running configuration before a fold that leaves the railway during a
     * run (Stop Using Autonomy, another configuration chosen), as turns are otherwise written only while idle (OB-189).
     */
    public void writeTheTurnsOwed()
    {
        if (ui.getModel() == null || !ui.getModel().hasAutoLayout()) return;

        writeTheTurns(ui.getModel().getAutoLayout(), ui.getAutonomySession());
    }

    /**
     * Levels the direction baseline whenever the railway is idle, so nothing is followed twice.
     *
     * Adam: "Reversals during the run should be ignored and not queued.  Only count reversals when nothing is running.
     * That way, there is no backlog."
     *
     * Called from the refresh, not the automation layer, which must not reach into the window; safe to repeat.
     */
    public void reconcileFacingWhenIdle()
    {
        try
        {
            if (ui.getModel() == null || !ui.getModel().hasAutoLayout()) return;

            Layout built = ui.getModel().getAutoLayout();

            // ONLY WHEN NOTHING IS RUNNING, which is the whole of the rule.  A train part way through
            // a journey is MEANT to disagree with the graph: it is between two copies.
            if (built.isRunning()) return;

            // What the railway turned around at its destination is written to the graph before the baseline is leveled,
            // or a manual "no, turn" there is invisible and the next dispatch offers paths for the wrong heading.
            AutonomySession session = ui.getAutonomySession();

            writeTheTurns(built, session);

            for (Point point : built.getPoints())
            {
                Locomotive loc = point.getCurrentLocomotive();

                if (loc == null || loc.getName() == null) continue;

                // The baseline is what the window last acted on.  Bringing it level here is what stops
                // the first idle echo re-following a turn the run already made.
                this.lastSeenDirection.put(loc.getName(), loc.goingForward());
            }
        }
        catch (Exception cannotReconcile)
        {
            // A DIAGRAM SLIGHTLY OUT OF DATE rather than a broken refresh.
            if (ui.getModel() != null) ui.getModel().log(cannotReconcile.getMessage());
        }
    }

    /**
     * Writes a square's occupant into the autonomy setup, after the layout has been changed.
     */

    private void rememberPlacement(Point point, TileGraph.TileKey tile, boolean byMenu)
    {
        AutonomySession session = ui.getAutonomySession();

        if (session == null) return;

        // What the saves did: shown by the menu's doors, logged by the keys', which fire constantly
        java.util.function.Consumer<org.traincontrol.automationui.AutonomyCompanionStore.Reconciliation> report =
            byMenu ? saved -> AutonomyReport.show(ui.dialogParent(), saved) : ui::noteIfTheSetupWasNotTidied;

        boolean setupStands = true;

        session.trains().placeLocomotive(tile,
            point.getCurrentLocomotive() == null ? null : point.getCurrentLocomotive().getName());

        // And its heading: with no stored facing, `placementCopy` falls through to copy 0, which nobody chose.
        if (point.getCurrentLocomotive() != null)
        {
            // And its tail: a train put down by hand has no arrival to watch, so the side it came in by is worked out,
            // or asked where trains may turn.  Decided before the move and only recorded here.
            String tail = this.tailAtTheLanding;

            // Read now, not after the tail question: a second Control+V in that wait (FR-100) overwrites these fields.
            final java.util.List<org.traincontrol.automation.Edge> roadBefore = this.roadBeforeTheLanding;
            final boolean sameSquareAsBefore = tile.equals(this.squareBeforeTheLanding);
            final String sideBefore = this.sideBeforeTheLanding;
            final TilePorts.Side facingChosen = this.facingChosenAtTheLanding;
            final TilePorts.Side facingFound = this.facingAtTheLanding;

            // The landing copy's side is not the train's heading (read before the move into `facingAtTheLanding`).  The
            // operator's answer wins, else `facingAfterAPaste` over the copies a train may stand on (OB-270).  Written
            // before the tail question.
            session.trains().setFacing(tile, facingChosen != null ? facingChosen
                : AutonomySession.facingAfterAPaste(
                    placeableFacings(tile), facingFound, point.getName()));

            // What the save before the tail question reconciled is said once it is answered (OB-305)
            final org.traincontrol.automationui.AutonomyCompanionStore.Reconciliation[] early = {null};

            setupStands = TailCrossedPrompt.recordTheTail(session, tile, ui.getModel().getAutoLayout(),
                point, tail, point.getCurrentLocomotive().getName(), roadBefore, sameSquareAsBefore, sideBefore, ui,
                ui.frame(), saved -> early[0] = saved, this.saving == null ? null : this.saving.tail);

            report.accept(early[0]);
        }

        // Not a setup the window has let go: one replaced in the wait was written by the reset that replaced it, and
        // saving it now would reconcile against pages the editor changed in place.
        if (setupStands) report.accept(session.saveOrLog(ui.getModel()));
    }

    /**
     * The copies of a square a train may be put down on, with their facings, by name in build order (OB-270): those
     * it could leave (OB-284), so a paste never saves a facing the train is not standing in.
     */
    private Map<String, TilePorts.Side> placeableFacings(
        TileGraph.TileKey square)
    {
        if (square == null || ui.getAutonomySession() == null || ui.getModel() == null || !ui.getModel().hasAutoLayout())
        {
            return new java.util.LinkedHashMap<>();
        }

        return ui.getAutonomySession().trains().departableFacingsFor(square, ui.getModel().getAutoLayout());
    }
}
