package org.traincontrol.gui.autonomy;

import org.json.JSONObject;
import org.traincontrol.automationui.AutonomySession;

/** The autonomy run's state, held by `AutonomyLifecycle`; the window and the gates read it through these methods. */
public final class AutonomyRun
{
    /** The setup for the loaded layout, built on demand by `AutonomyLifecycle.getAutonomySession`. */
    AutonomySession autonomySession;

    /** Why the setup would not read, or null; reset at every `getAutonomySession` attempt. */
    String autonomySetupUnreadable;

    /** The configuration the auto layout was generated from, or null on the legacy JSON path. */
    String activeDiagramConfiguration;

    // Set when the operator asks trains to stop, so a staging run that ends short of home because they
    // asked it to is not reported as a failure.  Volatile: written on the EDT, read on the run thread.
    volatile boolean gracefulStopRequested = false;

    // True from the moment a return-home run is committed until its worker has finished. isRunning() is false while
    // planning, so it cannot stand in: a second press would start a second worker over the first one's staging plan.
    volatile boolean stagingFlowActive = false;

    // From Start's press until its worker claims or gives up: Return Home stays grayed meanwhile (MT-1168).
    volatile boolean startPending;

    // Set when a setup edit could not be applied because autonomy was running: the file is then NEWER than the layout,
    // and the exit's save would fold the layout back over it.  Cleared by a rebuild that replaces the running layout.
    boolean setupEditDeclinedDuringRun;

    // While the exit's save folds: a save's report is logged, as a dialog would come up while TrainControl closes
    boolean savingOnTheWayOut;

    // The configuration whose name a reset forgot while its layout is still the model's: a load carrying the trains
    // across needs it, or it would read "nothing running".  Unload, a deleted setup and a railway switch forget it.
    String forgottenByTheReset;

    /**
     * The railway the settings below were read off, and its settings and timetable as it was built: what a fold
     * compares the railway against, to take only what the railway itself changed since.
     */
    Object settingsBuiltFor;

    JSONObject settingsAsBuilt;

    public AutonomySession session()
    {
        return autonomySession;
    }

    public String setupUnreadable()
    {
        return autonomySetupUnreadable;
    }

    public String activeConfiguration()
    {
        return activeDiagramConfiguration;
    }

    public void setActiveConfiguration(String name)
    {
        activeDiagramConfiguration = name;
    }

    public boolean stopRequested()
    {
        return gracefulStopRequested;
    }

    public void setStopRequested(boolean requested)
    {
        gracefulStopRequested = requested;
    }

    public boolean isStaging()
    {
        return stagingFlowActive;
    }

    public void setStartPending(boolean pending)
    {
        startPending = pending;
    }

    public boolean setupEditDeclined()
    {
        return setupEditDeclinedDuringRun;
    }

    public void setSetupEditDeclined(boolean declined)
    {
        setupEditDeclinedDuringRun = declined;
    }

    public void setSavingOnTheWayOut(boolean saving)
    {
        savingOnTheWayOut = saving;
    }

    public String forgottenByTheReset()
    {
        return forgottenByTheReset;
    }

    public void forgetTheReset()
    {
        forgottenByTheReset = null;
    }

    public Object settingsBuiltFor()
    {
        return settingsBuiltFor;
    }

    public JSONObject settingsAsBuilt()
    {
        return settingsAsBuilt;
    }

    public void setSettingsAsBuilt(JSONObject settings)
    {
        settingsAsBuilt = settings;
    }
}
