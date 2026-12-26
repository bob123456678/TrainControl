package org.traincontrol.gui;

import java.awt.Component;
import java.awt.Window;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.traincontrol.automation.Layout;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.TrackPower;
import org.traincontrol.util.I18n;
import org.traincontrol.model.ViewListener;

/**
 * The refusal gates: whether a door may send a train, edit a locomotive or the setup, or act while an editor holds the
 * diagram, and the sentence each refusal shows.  Static, over the window, whose doors keep a delegator each; every
 * field stays on `TrainControlUI`.
 */
public final class RunGates
{
    /** What a gate asks of the main window; each member is documented where `TrainControlUI` implements it. */
    public interface Main
    {
        boolean aRunHoldsTheSetup();
        boolean anEditorIsOpenOrOnItsWay();
        int autonomyErrorCount();
        boolean autonomyHasErrors();
        java.awt.Window dialogParent();
        org.traincontrol.automationui.AutonomySession getAutonomySession();
        org.traincontrol.model.ViewListener getModel();
        java.awt.Window stillShowing(java.awt.Window asked);
    }
    private RunGates()
    {
    }

    /**
     * Refuses to edit or delete a locomotive while a route that drives it is running, and says which route (autonomy's
     * refusal does not cover it, as a route runs by hand with autonomy idle).  Package-private for `LocomotiveActions`'
     * edit and delete doors; event thread only, as it shows a dialog.  True when the caller must not proceed.
     */
    public static boolean refuseWhileARouteDrivesIt(Main ui, Component source, String name)
    {
        if (ui.getModel() == null) return false;

        org.traincontrol.base.Route running = ui.getModel().runningRouteDriving(name);

        if (running == null) return false;

        JOptionPane.showMessageDialog(over(ui, source),
            I18n.f("loc.ui.errorLocomotiveDrivenByARunningRoute", name, running.getName()));

        return true;
    }
    /**
     * `refuseWhileARouteDrivesIt` of each of these locomotives in turn: the first a running route drives is refused
     * (OB-287).
     */
    public static boolean refuseWhileARouteDrivesAny(Main ui, Component source, java.util.Collection<String> names)
    {
        for (String name : names)
        {
            if (refuseWhileARouteDrivesIt(ui, source, name)) return true;
        }

        return false;
    }

    /**
     * Refuses to change the locomotive database while autonomy is running (MT-141), collected here so that a fifth
     * door is one call.  True when the caller must not proceed.
     */
    public static boolean refuseWhileAutonomyRunning(Main ui, Component source)
    {
        String why = whyAutonomyRunningRefuses(ui);

        if (why == null) return false;

        JOptionPane.showMessageDialog(over(ui, source), I18n.t(why));

        return true;
    }

    /** The message key `refuseWhileAutonomyRunning` would show now, or null: what grays its doors' menu items. */
    static String whyAutonomyRunningRefuses(Main ui)
    {
        return ui.getModel() != null && ui.getModel().isAutonomyRunning()
            ? "autolayout.ui.errorCannotEditLocomotivesWhileRunning" : null;
    }

    /** What a door that would start, send, export or load, rather than edit, says while a run holds the setup. */
    static final String WAIT_FOR_THE_TRAINS = "autolayout.ui.errorWaitForActiveLocomotivesToStop";

    /**
     * Refuses an edit while a run holds the setup (`aRunHoldsTheSetup`), with one sentence for autonomy and a route
     * alike (OB-370).  `putBack` (or null) runs before the modal message, to put back what the gesture changed.  True
     * when it refused.
     */
    static boolean refuseWhileARunHoldsTheSetup(Main ui, Component source, Runnable putBack)
    {
        return refuseWhileHeld(ui, source, putBack, ControlHints.NO_EDITS_WHILE_RUNNING);
    }

    /** The same for a door that must wait for the run rather than edit (`WAIT_FOR_THE_TRAINS`). */
    public static boolean refuseUntilTheTrainsStop(Main ui, Component source)
    {
        return refuseWhileHeld(ui, source, null, WAIT_FOR_THE_TRAINS);
    }

    /** The message key `refuseWhileARunHoldsTheSetup` would show now, or null: what grays its doors' menu items. */
    static String whyARunHoldingTheSetupRefuses(Main ui)
    {
        return ui.aRunHoldsTheSetup() ? ControlHints.NO_EDITS_WHILE_RUNNING : null;
    }

    private static boolean refuseWhileHeld(Main ui, Component source, Runnable putBack, String key)
    {
        if (!ui.aRunHoldsTheSetup()) return false;

        if (putBack != null) putBack.run();

        JOptionPane.showMessageDialog(over(ui, source), I18n.t(key));

        return true;
    }

    /**
     * Over the source; else the window whose door is being pressed, or the main window (OB-324): where the source is
     * not showing (MT-703), as a menu's item has left its window by the time it runs, the message went to Swing's
     * hidden frame, under an always-on-top main window.
     */
    private static Component over(Main ui, Component source)
    {
        return source == null || source == ui || !source.isShowing() ? ui.dialogParent() : source;
    }

    /**
     * Refuses an autonomy action while an editor holds the diagram, and says why: the banner is one button drawn before
     * the state it guards against, and loading would save the setup against a diagram somebody is editing (discarding
     * tiles they meant to Cancel) and rebuild the window under the open editor.  True when the caller must not proceed.
     */
    static boolean refuseWhileEditorOpen(Main ui, java.awt.Window asked)
    {
        if (!ui.anEditorIsOpenOrOnItsWay()) return false;

        // The dialog goes to the event thread; the ANSWER does not wait for it (OB-078): two callers ask this from a
        // raw worker thread, and a modal JOptionPane built off the EDT mispaints and can deadlock.  invokeLater rather
        // than invokeAndWait: blocking until a dialog is dismissed would hold a worker and, from the EDT, deadlock
        // outright.
        if (SwingUtilities.isEventDispatchThread())
        {
            JOptionPane.showMessageDialog(ui.stillShowing(asked), I18n.t("autosetup.ui.menuEditorOpen"));
        }
        else
        {
            SwingUtilities.invokeLater(() ->
                JOptionPane.showMessageDialog(ui.stillShowing(asked), I18n.t("autosetup.ui.menuEditorOpen")));
        }

        return true;
    }

    /**
     * Refuses a multi-unit link, an address change or a Central Station sync while an editor is open or on its way: each
     * can take a standing train off the railway, which the editor's Cancel would stand back over another.  Any thread;
     * true when the caller must not proceed.
     */
    public static boolean refuseALinkOrSyncWhileEditorOpen(Main ui, Component source)
    {
        if (!ui.anEditorIsOpenOrOnItsWay()) return false;

        Runnable say = () -> JOptionPane.showMessageDialog(over(ui, source),
            I18n.t("loc.ui.errorEditorOpenNoLinkOrSync"));

        if (SwingUtilities.isEventDispatchThread()) say.run();
        else SwingUtilities.invokeLater(say);

        return true;
    }

    /**
     * What but the power stops a train being sent now, or null; `refusedToSendATrain` asks for the doors.  An open editor
     * holds the diagram and no setup edit is made during a run (OB-047); a setup with errors sends nothing (MT-263).
     * What a door asks besides is its own (`RouteSearch.whyItCannotFit` for a hand send's path).  `startingAutonomy`:
     * the door is Start, which words a broken setup its own way.
     */
    static String whyNoTrainMayBeSent(TrainControlUI ui, boolean startingAutonomy)
    {
        String editing = whyEditingHoldsARun(ui);
        if (editing != null) return editing;

        // NOR WHILE THE DIAGRAM RELOADS AFTER A PAGE DOOR: the reset at its end forgot a run started meanwhile
        if (ui.refreshesUnderWay.get() > 0) return I18n.t("autosetup.ui.errorDiagramRefreshing");

        // NOR WHILE A ROUTE RUNS: a run must not begin under one, or a turn held for the route (`turnsHeldByARoute`) would
        // meet a run that began before it ended.  Adam: *"prevent starting autonomy etc if a route is still running"*
        if (ViewListener.aRouteIsExecuting(ui.getModel())) return TrainControlUI.routeRunningRefusal(
            ViewListener.executingRouteNames(ui.getModel()));

        return startingAutonomy ? ui.whyAutonomyStartIsRefused() : ui.whyAHandSendIsRefused();
    }

    /** Whether a door that sends a train stops here: told why, or offered the power, on which it is pressed `again`.
     * `refused`, the door's own questions, is asked before the power; true once it has said why not. */
    static boolean refusedToSendATrain(TrainControlUI ui, boolean startingAutonomy, BooleanSupplier refused, Runnable again)
    {
        // Another press waits for the power: only one start may come of it
        if (ui.powerAsked) return true;
        final String why = whyNoTrainMayBeSent(ui, startingAutonomy);
        if (why == null && ui.getModel().getPowerState()) return false;

        final Window asked = ui.dialogParent();
        final Runnable say = () ->
        {
            if (why == null) offerThePower(ui, asked, refused, again);
            else JOptionPane.showMessageDialog(ui.stillShowing(asked), why);
        };
        if (SwingUtilities.isEventDispatchThread()) say.run();
        else SwingUtilities.invokeLater(say);
        return true;
    }

    /** Asks to turn the power on for a door, and presses it again from the same window once it is on.  From the yes the
     * start is pending: a stop or a power cut since drops it without a word, as a stop does a pressed door's (OB-615). */
    private static void offerThePower(TrainControlUI ui, Window asked, BooleanSupplier refused, Runnable again)
    {
        if (ui.powerAsked) return;

        boolean yes = false;
        ui.powerAsked = true;
        try
        {
            yes = !refused.getAsBoolean() && TrackPower.ask(asked, ui, I18n.t("autolayout.ui.confirmPowerOnToStart"), false)
                == TrackPower.TURN_ON;
        }
        finally
        {
            ui.powerAsked = yes;
        }
        if (!yes) return;
        final ViewListener model = ui.getModel();
        final Layout railway = model.getAutoLayout();
        // Each only goes up, the epoch by one as the power comes on
        final IntSupplier stops = () -> railway.runs().gracefulStops() + railway.runs().stopsOrdered() + model.getPowerEpoch();
        final int unstopped = stops.getAsInt() + (model.getPowerState() ? 0 : 1);
        ui.aStartIsPending();
        new Thread(() ->
        {
            boolean confirmed = false;
            try
            {
                confirmed = TrackPower.turnOn(model);
            }
            finally
            {
                // The press was for the railway loaded then: a path of another is not this one's
                final String why = !confirmed ? "autolayout.ui.errorPowerNotConfirmed"
                    : model.getAutoLayoutIfLoaded() != railway ? "autosetup.ui.errorDiagramRefreshing" : null;
                SwingUtilities.invokeLater(() ->
                {
                    ui.powerAsked = false;
                    ui.giveBackWhatARefusalGrayed();
                    try
                    {
                        if (stops.getAsInt() <= unstopped)
                            ui.pressFromWindow(asked, why == null ? again : () -> ui.refusedByKey(I18n.t(why), true));
                        // Again for one taken as the door was pressed, which it may have counted as an earlier run's
                        if (stops.getAsInt() > unstopped) railway.runs().stopGracefully();
                    }
                    finally
                    {
                        ui.autonomyLifecycle().run().setStartPending(false);
                        // Grayed again by an answer that came during a message above
                        ui.returnHomeController().refreshReturnHomeButton();
                    }
                });
            }
        }, "TrainControl power on").start();
    }

    /**
     * Why no run may start during a setup edit, or null: an editor, Station Settings, or unsaved Autonomy tab typing.
     */
    public static String whyEditingHoldsARun(TrainControlUI ui)
    {
        if (ui.anEditorIsOpenOrOnItsWay()) return I18n.t("autosetup.ui.menuEditorOpen");
        if (ui.liveSetupMenus.panel() != null && ui.liveSetupMenus.panel().stationSettingsWindow() != null)
        {
            return I18n.t("autosetup.ui.errorStationSettingsOpen");
        }
        LocomotiveSettingsWindow settings = ui.locomotiveSettings;
        return settings != null && settings.holdsUnsavedAutonomyWork()
            ? I18n.t("autosetup.ui.errorLocomotiveSettingsUnsaved") : null;
    }

    /**
     * Whether this train may be sent by hand now as far as runs go: not while autonomy, a timetable or Return Home runs
     * or plans, nor while it is out itself; another train sent by hand does not stop it (FR-187).  Takes no monitor.
     */
    public static boolean mayBeSentByHandNow(TrainControlUI ui, org.traincontrol.automation.Layout railway,
        org.traincontrol.base.Locomotive train)
    {
        return !ui.autonomyLifecycle().run().isStaging() && !railway.isAutoRunning() && !railway.isStagingInProgress()
            && !railway.runs().isAlreadyUnderway(train);
    }

    /**
     * Why a train may not be sent by hand right now, or null when it may (MT-263): a hand send is refused on the
     * question Start is refused on, `autonomyHasErrors`, asked before the reversal question.
     */
    static String whyAHandSendIsRefused(Main ui)
    {
        if (!ui.autonomyHasErrors()) return null;

        org.traincontrol.automationui.AutonomySession asked = ui.getAutonomySession();

        return whyAHandSendIsRefused(ui.autonomyErrorCount(), asked == null ? 0 : asked.checks().blockingProblemCount());
    }

    /**
     * The words for a refused hand send: the setup's own - *"This setup cannot be used yet"*, with the count - never
     * Start's, which say AUTONOMY cannot start.  Through the Start rule so each sentence is chosen in one place: the
     * error findings where there are any, otherwise the problems that stop the setup being built.  Returns it
     * translated.
     */
    static String whyAHandSendIsRefused(int errors, int blocking)
    {
        return TrainControlUI.whyAutonomyWillNotStart(0, errors > 0 ? errors : blocking, true);
    }
}
