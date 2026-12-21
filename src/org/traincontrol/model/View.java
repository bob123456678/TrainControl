package org.traincontrol.model;

import org.traincontrol.base.Locomotive;
import java.util.List;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Route;

/**
 * Interface for a generic train control GUI
 * @author Adam
 */
public interface View
{
    /**
     * Regenerates locomotive display after a change occurred
     */
    public void repaintLoc();
    public void repaintLoc(boolean force, List<Locomotive> locs);

    /**
     * Regenerates a switch display
     */
    public void repaintSwitches();
    public void repaintSwitch(int id, Accessory.accessoryDecoderType protocol);

    /**
     * A feedback has changed state.  Only the route editor's capture wants this: capturing a CONDITION means "run this
     * when the railway looks like it does now", and half of what a condition can say is about sensors.  Named for what
     * happened rather than for what to redraw: the tiles repaint themselves.
     *
     * @param name the feedback's name, as a route command spells it
     * @param state whether it is now occupied
     */
    public void feedbackChanged(String name, boolean state);

    /**
     * Follows a locomotive's new name into the autonomy setup, in every configuration.  The setup holds locomotives by
     * NAME and lives with the interface rather than the model, so the model cannot repair it itself; left alone, an
     * inactive configuration goes on naming a locomotive that no longer exists, and parseAuto answers a name it cannot
     * find by invalidating the whole layout.
     *
     * @param from the old name
     * @param to the new name
     */
    public void autonomyLocomotiveRenamed(String from, String to);

    /**
     * The same for a locomotive that has been deleted: it is taken out rather than followed.
     *
     * @param name the locomotive that no longer exists
     */
    public void autonomyLocomotiveDeleted(String name);

    /**
     * Follows a route's new id into an open route editor and the autonomy setup, in every configuration (OB-577).
     *
     * @param from the old id
     * @param to the new id
     * @return the setup's files that kept the old id; empty off the event thread, where the window says them itself
     */
    public List<String> routeRenumbered(int from, int to);

    /** Tells the user these files do not yet have a route's new id, `to` (OB-579). */
    public void routeIdNotWritten(int to, List<String> files);

    /**
     * Lets an open route editor forget a deleted route's id (OB-580).
     *
     * @param id the deleted route's id
     */
    public void routeDeleted(int id);
    
    /**
     * Regenerates the layout display
     */
    public void repaintLayout();
    
    /**
     * Updates the power state;
     */
    public void updatePowerState();
    
    /**
     * Logs a message
     */
    public void log(String message);

    /** Logs a message at a level: SEVERE an error, WARNING a warning, anything less a notice (FR-190). */
    default void log(String message, java.util.logging.Level level)
    {
        log(message);
    }
    
    /**
     * Callback with latency info
     */
    public void updateLatency(double latency);
    
    /**
     * Alerts that an emergency stop condition was triggered
     */
    public void emergencyStopTriggered(Route r);

    /**
     * Tells the window that a route has begun running, so that it can show it (FR-137).  May be called from the route's
     * own thread.
     *
     * @param r the route that has begun
     */
    public void routeStarted(Route r);

    /**
     * Tells the window that a route has finished running, so that what it held off while the route ran can be done: a
     * locomotive's direction change the setup did not follow (`TrainControlUI.followTheTurn`).  May be called from the
     * route's own thread.
     *
     * @param r the route that has finished
     */
    public void routeFinished(Route r);

    /**
     * Asks whether to carry on with a route that has hit a conflict PART WAY THROUGH.  Only asked when a person started
     * the route; the s88 trigger door has nobody to ask, so it sets none of its accessories and runs the rest.
     *
     * THIS BLOCKS THE ROUTE, not merely its accessories: it is called on the route's own thread.  A route carrying an
     * emergency stop never gets here (MT-247).
     *
     * @param r the route part way through executing
     * @param accessory the accessory autonomy has taken since the route started
     * @param reason the message key the route would have logged for this refusal, so the question names the right one
     * @return true to set this accessory and run the rest of the route; false to CANCEL THE ROUTE
     */
    public boolean confirmRouteConflictMidway(Route r, String accessory, String reason);

    /**
     * Shows a non-blocking alert dialog to the user (used by autonomy to report a path that could not
     * be configured).  Must not block the calling thread.
     * @param message the message to display
     */
    public void showAutonomyAlert(String message);

    /**
     * Tells the user the first sync with the Central Station failed and asks whether to try it again (OB-338).
     * Called on the start-up thread, which waits for the answer.
     * @param error what went wrong
     * @return true to sync again; false to exit, which is also what closing the window means
     */
    public boolean offerResync(String error);

    /**
     * Tells the user the sync reached the Central Station but could not read part of what it sent, which was left as it
     * was (FR-169).  Must not block the calling thread.
     */
    public void showSyncPartial();
    /** Tells the user the layout folder would not read at the start, so the station's layout stands in (FR-245). */
    public void showLayoutFolderHeld(String folder);

    /**
     * Warns that the Central Station cut the track power by itself after a short circuit (OB-426).  Must not block the
     * calling thread.
     *
     * @param channel the output that tripped, as the station numbers it
     */
    public void showPowerCut(int channel);

    // Tells us which key(s) a locomotive is bound to
    public List<String> getAllLocButtonMappings(Locomotive l);

    /** The autonomy setup's answers with this window open (FR-327); null where the view has none. */
    default org.traincontrol.automationui.AutonomySetup.Window autonomySetupWindow(ViewListener station)
    {
        return null;
    }
}
