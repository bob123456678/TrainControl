package org.traincontrol.gui.util;

import org.traincontrol.model.ViewListener;

/** What a feature's `Main` asks of the window whatever the feature is; the rest it declares itself (FR-364). */
public interface FeatureMain
{
    ViewListener getModel();
    /** The parent of the feature's dialogs. */
    java.awt.Frame frame();

    /** The `Main` of a feature that shows or changes the autonomy setup. */
    interface WithSetup extends FeatureMain
    {
        boolean aRunHoldsTheSetup();
        /** The open setup, built when there is none yet; null without a local layout or while it cannot be read. */
        org.traincontrol.automationui.AutonomySession getAutonomySession();
        boolean isAutonomyBusy();
        /** Refuses, said over `source`, while a run holds the setup. */
        boolean refuseWhileARunHoldsTheSetup(java.awt.Component source);
        void repaintLayout();
    }
}
