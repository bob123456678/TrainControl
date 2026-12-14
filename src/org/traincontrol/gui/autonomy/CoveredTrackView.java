package org.traincontrol.gui.autonomy;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.gui.util.CoalescedWorker;
import org.traincontrol.gui.util.SettledQuestion;

/**
 * The marks a standing train puts on the track diagram, worked out on `CoveredTrackRenderer` and never on the event
 * thread (OB-192), coalesced so the last ask always lands, with a bounded wait for them to have landed.  The marks, the
 * flags and the pool are its own; the ask and the loop are `CoalescedWorker`'s.
 */
public final class CoveredTrackView extends SettledQuestion
{
    /** What the covered track asks of the main window; each member is documented where the window implements it. */
    public interface Main
    {
        AutonomySession getAutonomySession();
        org.traincontrol.model.ViewListener getModel();
        boolean isAutonomyLoaded();
        void repaintTheWashWhereItChanged(Map<TileGraph.TileKey, Set<TileGraph.RouteId>> was,
            Map<TileGraph.TileKey, Set<TileGraph.RouteId>> now,
            Map<TileGraph.TileKey, Set<TileGraph.RouteId>> wasBlocked,
            Map<TileGraph.TileKey, Set<TileGraph.RouteId>> nowBlocked);
    }

    private final Main ui;

    /** The squares a standing train lies across, cached as the diagram asks per square; replaced wholesale, any thread. */
    private volatile Map<TileGraph.TileKey, Set<TileGraph.RouteId>> coveredTrack = Collections.emptyMap();

    /** The squares standing trains have blocked: those a train's tail claims (OB-280), per road (OB-208), at idle too. */
    private volatile Map<TileGraph.TileKey, Set<TileGraph.RouteId>> blockedTrack = Collections.emptyMap();

    private volatile CoveredTrackAsk coveredTrackSubject = null;
    private final AtomicBoolean coveredTrackDirty = new AtomicBoolean(false);
    /** Whether a worker is already on the job, so a burst of asks makes one pass rather than many. */
    private final AtomicBoolean coveredTrackInFlight = new AtomicBoolean(false);
    private final Object coveredTrackSettled = new Object();

    /** Its own thread, since `AutonomyRenderer` sleeps `REPAINT_ROUTE_INTERVAL` before every repaint; the captions share it. */
    final ExecutorService CoveredTrackRenderer = CoalescedWorker.daemon("CoveredTrackRenderer");

    public CoveredTrackView(Main ui)
    {
        this.ui = ui;
    }

    /** The worker, for the window to let its idle thread end when it closes. */
    public ExecutorService pool()
    {
        return CoveredTrackRenderer;
    }

    /**
     * Asks for both of the marks a standing train puts on the diagram to be worked out again.
     *
     * **NOT ON THE EVENT THREAD, EVER (OB-192)**: the answer comes from `Layout.edgesCoveredByStandingTrains`, which is
     * `synchronized` on the `Layout`, so it is worked out on a worker, and the worker gives the `Layout` monitor back
     * before it touches anything of this window's.
     *
     * @see #awaitSettled(long) for waiting until the answer has landed
     */
    public void refreshCoveredTrack()
    {
        // Captured here, on the caller's thread: both getters BUILD when there is nothing yet (`getAutoLayout()`
        // constructs a `Layout`, `getAutonomySession()` opens the setup off disk), and neither belongs on a worker;
        // `hasAutoLayout` so a question about what is covered does not bring a railway into being.  And only with a
        // setup loaded (OB-307: "orange should only be painted with autonomy loaded"): a railway object outlives the
        // setup it was loaded from.
        org.traincontrol.automation.Layout railway = this.ui.getModel() != null && this.ui.getModel().hasAutoLayout()
            && this.ui.isAutonomyLoaded() ? this.ui.getModel().getAutoLayout() : null;

        this.coveredTrackSubject = new CoveredTrackAsk(railway, railway == null ? null : this.ui.getAutonomySession());

        this.coveredTrackDirty.set(true);

        askForCoveredTrack();
    }

    /**
     * Puts one worker on the job, unless one is already on it, COALESCED (`CoalescedWorker`): the refresh runs on every
     * monitor tick of a run and at both ends of every path, and the answer can take as long as a dispatch holds the
     * railway's monitor.
     */
    void askForCoveredTrack()
    {
        CoalescedWorker.ask(this.coveredTrackInFlight, this.coveredTrackDirty, this.CoveredTrackRenderer,
            this::workOutCoveredTrack, this::settle, this::askForCoveredTrack);
    }

    /**
     * One pass of `refreshCoveredTrack`'s work, on a worker thread.
     *
     * @see #refreshCoveredTrack()
     */
    void workOutCoveredTrack()
    {
        CoveredTrackAsk ask = this.coveredTrackSubject;

        Map<TileGraph.TileKey, Set<TileGraph.RouteId>> found = Collections.emptyMap();

        Map<TileGraph.TileKey, Set<TileGraph.RouteId>> greyed = Collections.emptyMap();

        Map<TileGraph.TileKey, Set<TileGraph.RouteId>> was = this.coveredTrack;

        Map<TileGraph.TileKey, Set<TileGraph.RouteId>> wasBlocked = this.blockedTrack;

        try
        {
            if (ask != null && ask.railway != null && ask.setup != null)
            {
                found = ask.setup.covered().routesCoveredByStandingTrains(ask.railway);

                // The gray is not bounded to a running railway, and this is the one place that decides it:
                // `Layout.isPathClear` sweeps the covered edges at every time, because a tail lying across the rail is
                // a physical fact.  The guard and the affordance ask one question (OB-057/OB-090).  The extent is the
                // squares the railway claims (OB-280).
                greyed = ask.setup.covered().routesBlockedByStandingTrains(ask.railway);
            }
        }
        catch (Exception cannotWorkItOut)
        {
            // NOTHING MARKED rather than a broken diagram.  A picture nobody can read is worse
            // than a protection nobody can see.
            found = Collections.emptyMap();
            greyed = Collections.emptyMap();
        }

        this.coveredTrack = found;
        this.blockedTrack = greyed;

        // And the tiles that changed are redrawn (OB-180): the wash is decided when a tile is DRAWN, and a tile is only
        // drawn when its own accessory, feedback or route changes.  Reached on every path out of the computation above,
        // including the failed one, since ungraying is where the old tiles most need repainting.  Only what CHANGED,
        // because the refresh runs whenever anything about a train changes.
        this.ui.repaintTheWashWhereItChanged(was, this.coveredTrack, wasBlocked, this.blockedTrack);
    }

    public Set<TileGraph.TileKey> washedSquares()
    {
        Set<TileGraph.TileKey> held = new java.util.HashSet<>(coveredTrack.keySet());
        held.addAll(blockedTrack.keySet());
        return held;
    }

    public boolean isTrackBlocked(TileGraph.TileKey square)
    {
        return square != null && blockedTrack.containsKey(square);
    }

    public Set<TileGraph.RouteId> blockedRoutesAt(TileGraph.TileKey square)
    {
        return roadsAt(blockedTrack, square);
    }

    public boolean isTrackCovered(TileGraph.TileKey square)
    {
        return square != null && coveredTrack.containsKey(square);
    }

    public Set<TileGraph.RouteId> coveredRoutesAt(TileGraph.TileKey square)
    {
        return roadsAt(coveredTrack, square);
    }

    /** A square's roads in `track`; never null. */
    private static Set<TileGraph.RouteId> roadsAt(Map<TileGraph.TileKey, Set<TileGraph.RouteId>> track,
        TileGraph.TileKey square)
    {
        if (square == null) return Collections.emptySet();
        Set<TileGraph.RouteId> roads = track.get(square);
        return roads == null ? Collections.<TileGraph.RouteId>emptySet() : roads;
    }

    @Override
    protected Object settledLock()
    {
        return this.coveredTrackSettled;
    }

    /**
     * A refresh is outstanding while a worker is on it or one is asked for: asking for the marks and looking at them are
     * two moments, which anything that READS `coveredTrack` or `blockedTrack` right after asking (in practice a test) bridges.
     */
    @Override
    protected boolean outstanding()
    {
        return this.coveredTrackInFlight.get() || this.coveredTrackDirty.get();
    }

    @Override
    protected void giveUp()
    {
        this.coveredTrackInFlight.set(false);
    }

    /** The railway and setup a refresh runs against, captured together since `parseAuto` replaces the `Layout`. */
    static final class CoveredTrackAsk
    {
        final Layout railway;

        final AutonomySession setup;

        CoveredTrackAsk(Layout railway,
            AutonomySession setup)
        {
            this.railway = railway;
            this.setup = setup;
        }
    }
}
