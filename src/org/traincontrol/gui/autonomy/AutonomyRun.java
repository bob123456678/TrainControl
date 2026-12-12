package org.traincontrol.gui.autonomy;

import org.json.JSONObject;
import org.traincontrol.automationui.AutonomySession;

/** The autonomy run's state, held by `AutonomyLifecycle`; the window and the gates read it through these methods. */
public final class AutonomyRun
{
    AutonomySession autonomySession;
    String autonomySetupUnreadable;
    String activeDiagramConfiguration;

    // Volatile: written on the event thread, read by the run's threads.
    volatile boolean gracefulStopRequested = false;
    // From Return Home's commit until its worker ends; planning is not `isRunning()`.
    volatile boolean stagingFlowActive = false;
    // From Start's press until its worker claims or gives up (MT-1168).
    volatile boolean startPending;

    // A setup edit a run declined: the file is newer than the running layout until a rebuild replaces it.
    volatile boolean setupEditDeclinedDuringRun;
    // While the exit's save folds, so its report is logged rather than shown.
    boolean savingOnTheWayOut;
    // The configuration a reset forgot while its railway is still loaded.
    String forgottenByTheReset;

    // The railway as built, which a fold compares against.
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
