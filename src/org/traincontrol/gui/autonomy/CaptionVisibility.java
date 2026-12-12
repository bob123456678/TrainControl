package org.traincontrol.gui.autonomy;

import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.gui.util.CoalescedWorker;

/**
 * Which station captions autonomy can never choose, worked out on `CoveredTrackRenderer` rather than on the event
 * thread, coalesced as the covered marks are, and painted on the event thread when the answer lands.
 */
public final class CaptionVisibility
{
    /** What the caption rule asks of the main window; each member is documented where `TrainControlUI` implements it. */
    public interface Main
    {
        org.traincontrol.automationui.AutonomySession autonomySession();
        org.traincontrol.model.ViewListener getModel();
        void paintCaptionsFromTheAnswer();
    }

    private final Main ui;

    /** The squares autonomy can NOT choose; null until a pass has answered, read as "show the caption". */
    private volatile Set<TileGraph.TileKey> captionsAutonomyCannotChoose = null;

    private volatile CoveredTrackView.CoveredTrackAsk captionVisibilitySubject = null;
    private final AtomicBoolean captionVisibilityDirty = new AtomicBoolean(false);
    /** Whether a worker is already on the job, so a burst of asks makes one pass rather than many. */
    private final AtomicBoolean captionVisibilityInFlight = new AtomicBoolean(false);
    private final ExecutorService CoveredTrackRenderer;

    public CaptionVisibility(Main ui, CoveredTrackView coveredTrack)
    {
        this.ui = ui;
        this.CoveredTrackRenderer = coveredTrack.CoveredTrackRenderer;
    }

    /** Whether a caption on this square shows: hidden only where the last answer says autonomy cannot choose it. */
    public boolean shows(TileGraph.TileKey station)
    {
        Set<TileGraph.TileKey> hidden = this.captionsAutonomyCannotChoose;
        return hidden == null || !hidden.contains(station);
    }

    /**
     * Re-applies the caption rule to every label the diagram currently holds, for the moments when the ANSWER changes
     * without the labels being rebuilt (the setting toggled, a configuration loaded or unloaded); visibility is
     * otherwise decided once, as each label is registered.
     *
     * **WORKED OUT ON A WORKER AND PAINTED WHEN IT LANDS**: the rule reaches `Layout.isChoosableByAutonomy`,
     * `synchronized` on the `Layout`, once per captioned square, and a loop on the event thread parked it on the
     * railway's monitor for the length of a dispatch (the same fix, for the same reason, as `refreshCoveredTrack`).
     */
    public void refreshCaptionVisibility()
    {
        // Captured here, on the caller's thread, for the reason `refreshCoveredTrack` gives: both getters BUILD when there is nothing yet.
        // The session comes off the FIELD rather than the lazy getter, which parses every page and can raise a dialog.
        org.traincontrol.automation.Layout railway =
            this.ui.getModel() != null && this.ui.getModel().hasAutoLayout() ? this.ui.getModel().getAutoLayout() : null;

        this.captionVisibilitySubject = new CoveredTrackView.CoveredTrackAsk(railway, this.ui.autonomySession());

        this.captionVisibilityDirty.set(true);

        askForCaptionVisibility();
    }

    /**
     * Puts one worker on "which squares can autonomy choose", unless one is already on it, COALESCED (`CoalescedWorker`).
     * On `CoveredTrackRenderer` rather than a pool of its own: this answer changes with the SETUP, a handful of times a
     * session, and it has no await, so it settles with no lock.
     */
    void askForCaptionVisibility()
    {
        CoalescedWorker.ask(this.captionVisibilityInFlight, this.captionVisibilityDirty, this.CoveredTrackRenderer,
            this::workOutCaptionVisibility, () -> this.captionVisibilityInFlight.set(false), this::askForCaptionVisibility);
    }

    /**
     * Asks the railway which squares autonomy can choose, off the event thread, and paints the answer.  Any copy of a
     * square autonomy could choose is enough: a square split into several Points is one place to the person looking,
     * and hiding its name because one direction is barred would be a lie about the other.  `isChoosableByAutonomy`, NOT
     * `isDestination` (which left an inactive terminus's name showing): it is answered by the standing bars in
     * `barredFromAutonomy`.
     *
     * @see #refreshCaptionVisibility()
     */
    void workOutCaptionVisibility()
    {
        CoveredTrackView.CoveredTrackAsk ask = this.captionVisibilitySubject;

        Set<TileGraph.TileKey> cannot = null;

        if (ask != null && ask.railway != null && ask.setup != null)
        {
            Set<TileGraph.TileKey> found = new java.util.HashSet<>();

            try
            {
                for (TileGraph.TileKey square
                    : ask.setup.getStationIndex().squares())
                {
                    boolean choosable = false;

                    for (org.traincontrol.automation.Point point
                        : autonomyPointsForTile(ask.railway, ask.setup, square))
                    {
                        if (ask.railway.isChoosableByAutonomy(point))
                        {
                            choosable = true;
                            break;
                        }
                    }

                    if (!choosable) found.add(square);
                }
            }
            catch (RuntimeException replaced)
            {
                // The layout or the setup is being rebuilt underneath this pass; the next ask
                // catches up.  Not logged: a burst would fill the log with one moment.
                return;
            }

            cannot = java.util.Collections.unmodifiableSet(found);
        }

        // DISCARDED IF THE SETUP MOVED ON: `parseAuto` replaces the Layout wholesale, and an answer about the graph
        // just thrown away must not hide captions on the one that replaced it.
        if (ask != this.captionVisibilitySubject) return;

        this.captionsAutonomyCannotChoose = cannot;

        javax.swing.SwingUtilities.invokeLater(this.ui::paintCaptionsFromTheAnswer);
    }

    /** Every Point standing for a square, occupied or not, from the railway and setup the pass's ask captured. */
    private static java.util.List<org.traincontrol.automation.Point> autonomyPointsForTile(
        org.traincontrol.automation.Layout railway, org.traincontrol.automationui.AutonomySession session,
        TileGraph.TileKey station)
    {
        if (station == null || railway == null || session == null) return new java.util.ArrayList<>();

        // `pointsAt` falls back to the square each Point was built for, so a renamed station still finds its Points.
        return session.getStationIndex().pointsAt(railway, station);
    }
}
