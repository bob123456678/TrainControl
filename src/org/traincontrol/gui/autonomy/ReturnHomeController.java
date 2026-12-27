package org.traincontrol.gui.autonomy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import javax.swing.JOptionPane;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.util.CoalescedWorker;
import org.traincontrol.gui.util.OnMouse;
import org.traincontrol.gui.util.SettledQuestion;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.widgets.DetailsArea;
import org.traincontrol.gui.widgets.TurningArc;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;

/**
 * Return Home: the button's state, worked out off the event thread by the triage's ask, settle and await machine; its
 * right-click menu; the press, which plans and runs the trains home; the sentence for each outcome; and the turning
 * mark on a button.
 */
public final class ReturnHomeController extends SettledQuestion
{
    private final Main ui;
    private final Controls controls;

    /** The buttons Return Home grays while it runs, drawn by the window's form. */
    public static final class Controls
    {
        final javax.swing.JButton executeTimetable, returnHomeButton;
        final javax.swing.JToggleButton timetableCapture;

        public Controls(javax.swing.JButton executeTimetable, javax.swing.JButton returnHomeButton,
            javax.swing.JToggleButton timetableCapture)
        {
            this.executeTimetable = executeTimetable;
            this.returnHomeButton = returnHomeButton;
            this.timetableCapture = timetableCapture;
        }
    }

    /** What the railway last said about sending trains home; null means there is work to do. */
    private volatile HomeStaging.Outcome returnHomeTriage = null;

    /** The paused trains standing away from their homes when the railway last answered (OB-355). */
    private volatile List<Locomotive> returnHomeTriagePausedAway = new ArrayList<>();
    private volatile Layout returnHomeTriageSubject = null;
    /** Whether the answer is out of date - set by an ask, cleared by the pass that answers it. */
    private final java.util.concurrent.atomic.AtomicBoolean returnHomeTriageDirty
        = new java.util.concurrent.atomic.AtomicBoolean(false);

    /** Whether a worker is already on the job, so a burst of asks makes one pass rather than many. */
    private final java.util.concurrent.atomic.AtomicBoolean returnHomeTriageInFlight
        = new java.util.concurrent.atomic.AtomicBoolean(false);
    private final Object returnHomeTriageSettled = new Object();

    /** Its own thread: `AutonomyRenderer` sleeps before every route repaint and would delay this answer. */
    private final ExecutorService ReturnHomeTriageRenderer = CoalescedWorker.daemon("ReturnHomeTriageRenderer");

    /** What Return Home asks of the main window; its widgets it reads there itself (FR-259). */
    public interface Main
    {
        boolean aRunHoldsTheSetup();
        boolean anEditorIsOpenOrOnItsWay();
        AutonomyLifecycle autonomyLifecycle();
        boolean canUseAutonomy();
        int claimTheRunPastTheGate(Layout railway, java.awt.Window asked, boolean staging, int gracefulAtPress);
        java.awt.Window dialogParent();
        boolean diagramRefreshUnderWay();
        java.awt.Frame frame();
        AutonomySession getAutonomySession();
        void giveBackTheRunButtons(boolean ours);
        org.traincontrol.model.ViewListener getModel();
        boolean isAutonomyBusy();
        boolean isDisplayable();
        boolean isLocalLayout();
        boolean isReturnHomeOffered();
        void placeEveryTrainAtHomeByHand(String confirmKey, java.util.function.Supplier<String> whyNot,
            java.util.function.Consumer<String> said);
        void refreshWhatWaitsForTheTrains();
        boolean refusedToSendATrain(boolean startingAutonomy, java.util.function.BooleanSupplier refused, Runnable again);
        void repaintAutoLocList(boolean external);
        String sayWhyAutonomyEditorCannotOpen(String why);
        javax.swing.KeyStroke shortcutKeys(String row);
        void showReturnHomeWorking(boolean working);
        java.awt.Window stillShowing(java.awt.Window asked);
        TimetableTab timetableTab();
        String whyAutonomyIsUnavailable();
        String whyReturnHomeIsNotOffered();
        String whyTheSetupCannotBeRead();
    }

    public ReturnHomeController(Main ui, Controls controls)
    {
        this.ui = ui;
        this.controls = controls;
    }

    private AutonomyRun run()
    {
        return this.ui.autonomyLifecycle().run();
    }

    /** The worker, for the window to let its idle thread end when it closes. */
    public ExecutorService pool()
    {
        return ReturnHomeTriageRenderer;
    }

    /**
     * Sends every locomotive back to the station it started on, from the button and both right-click menus.  Planning
     * and the run are off the EDT.
     */
    public void requestReturnToHome()
    {
        // The window that pressed it, for what the worker below has to say
        final java.awt.Window asked = this.ui.dialogParent();

        final java.util.function.BooleanSupplier refused = () ->
        {
            final boolean busy = this.ui.isAutonomyBusy();
            final Layout loaded = this.ui.getModel().getAutoLayout();
            if (!busy && loaded.isValid()) return false;
            refreshReturnHomeButton();
            JOptionPane.showMessageDialog(asked, busy
                ? describeStagingOutcome(HomeStaging.Outcome.LOCOMOTIVES_RUNNING, null) : whyTheRailwayIsInvalid(loaded));
            return true;
        };

        // As Start Autonomy: through the one gate (editor, setup per MT-263, power) every train-moving door uses
        if (this.ui.refusedToSendATrain(false, refused, this::requestReturnToHome)) return;

        final Layout layout = this.ui.getModel().getAutoLayout();

        // The stops counted at the press: the plan runs with them, so a Yes or Graceful Stop since starts nothing.
        // Before the claim, from which a Graceful Stop is taken (OB-615).
        final int stopsAtPress = layout.runs().stopsOrdered();
        final int gracefulAtPress = layout.runs().gracefulStops();
        if (refused.getAsBoolean()) return;
        // Claimed on the Layout in one step with its check, for the other doors and the guards that ask the model
        if (layout.runs().claimTheRun(true) == 0)
        {
            refused.getAsBoolean(); // a run begun since
            return;
        }

        // The triage is not asked here (OB-192): the event thread must not take the `Layout` monitor.  A trivial
        // outcome arrives through `plan()` and is reported below, off this thread.

        // Borrowed, not replaced: the plan occupies the timetable only while it runs, and it goes back afterwards.
        final List<TimetablePath> borrowedTimetable = new ArrayList<>(layout.getTimetable());

        // Cleared per run, so a stop from an earlier one cannot excuse this one ending short
        run().gracefulStopRequested = false;

        // Disabled now, not at execution start; the flag makes it stick against repaints during planning.
        run().stagingFlowActive = true;
        this.controls.returnHomeButton.setEnabled(false);

        // A turning mark on the button while the plan is worked out (FR-077): the search can take seconds
        this.ui.showReturnHomeWorking(true);
        this.controls.executeTimetable.setEnabled(false);

        // And the capture toggle (OB-101): grayed says the railway is busy
        this.controls.timetableCapture.setEnabled(false);

        // and the settings, which wait for the trains as these do
        this.ui.refreshWhatWaitsForTheTrains();

        new Thread(() ->
        {
            // The run's claim, non-zero where this flow took those two buttons; set on the event thread
            final int[] claim = {0};

            try
            {
                // The Auto tab stops offering paths while this flow owns the railway, as while autonomy runs
                this.ui.repaintAutoLocList(true);

                // Planned once: planning twice can give different answers (getNeighbors shuffles)
                HomeStaging.Plan plan = layout.loadReturnToHomeTimetable();

                // The plan is known, whatever it says - the run that follows has its own marks.
                SwingUtilities.invokeLater(() -> this.ui.showReturnHomeWorking(false));

                if (!plan.isPossible())
                {
                    final List<String> whys = plan.getOutcome() == HomeStaging.Outcome.IMPOSSIBLE
                        ? namesWithHomes(plan) : null;

                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this.ui.stillShowing(asked),
                        describeStagingPlan(plan, whys)));

                    return;
                }

                // The start shared with Execute Timetable, on the event thread where the gate's checkbox lives; a
                // refusal ends the flow and the finally hands the timetable back.  No Graceful Stop (OB-565) since the
                // press, asked in the turn that claims the run and offers Graceful Stop, so no stop falls between.
                try
                {
                    SwingUtilities.invokeAndWait(() ->
                    {
                        if (run().gracefulStopRequested) return;

                        claim[0] = this.ui.claimTheRunPastTheGate(layout, asked, true, gracefulAtPress);
                        if (claim[0] != 0) this.controls.timetableCapture.setSelected(layout.isTimetableCapture());
                    });
                }
                catch (InterruptedException | java.lang.reflect.InvocationTargetException gate)
                {
                    this.ui.getModel().log(gate);

                    return;
                }

                if (claim[0] == 0) return;

                // So the operator sees what is about to run; from this thread, as repaintTimetable waits on the Layout
                // monitor
                this.ui.timetableTab().repaintTimetable();

                // Blocks until every train has arrived, not merely until the last one set off
                final boolean completed = layout.executeTimetable(stopsAtPress, gracefulAtPress, claim[0]);

                // Asked outright rather than trusting the boolean: one occupancy read; a paused train is not short
                // (FR-117)
                HomeStaging.Outcome after = layout.triageReturnToHome();

                final boolean everyoneHome = after == HomeStaging.Outcome.ALREADY_HOME
                    || after == HomeStaging.Outcome.PAUSED_AWAY;

                SwingUtilities.invokeLater(() ->
                {
                    // A give-up stopped the whole run and a log line goes unseen; a graceful stop is not reported.
                    if (!completed || (!everyoneHome && !run().gracefulStopRequested))
                    {
                        JOptionPane.showMessageDialog(this.ui.stillShowing(asked),
                            I18n.t("autolayout.ui.errorReturnToHomeStopped"));
                    }
                });
            }
            finally
            {
                // And here as well, for a plan that threw: the mark must never outlive the flow.
                SwingUtilities.invokeLater(() -> this.ui.showReturnHomeWorking(false));

                // Released before the buttons come back, so no surface offers the action meanwhile
                run().stagingFlowActive = false;

                // A run this flow claimed but never started gives the claim back with the flow's
                if (claim[0] != 0) layout.stopLocomotives();
                layout.setStagingInProgress(false);

                // Hands the timetable back, in the finally so it survives every way out; setTimetable clears the
                // sequential flag
                layout.setTimetable(borrowedTimetable);

                // Re-enabled in a finally, or an exception would leave Start Autonomy dead; read in the posted turn, after
                // the gate's
                SwingUtilities.invokeLater(() ->
                {
                    this.controls.timetableCapture.setEnabled(true);
                    this.ui.giveBackTheRunButtons(claim[0] != 0);
                });

                // Off the EDT as the pre-run repaint; a path still unwinding may hold the monitor
                this.ui.timetableTab().repaintTimetable();

                // Repainted here, not by the end-of-path callback, which runs before stopLocomotives(); full, to
                // rebuild panels
                this.ui.repaintAutoLocList(false);
            }
        }).start();
    }

    /** Why no return home is on offer, each name whole, over any `whys` in a list; NO_PLAN_FOUND claims no impossibility. */
    private Object describeStagingPlan(HomeStaging.Plan plan, List<String> whys)
    {
        return whys != null ? DetailsArea.message(I18n.f("autolayout.ui.errorCannotReachHome", "").trim(), whys)
            : describeStagingOutcome(plan.getOutcome(), plan.getBlocked(), WrappingOptionPaneUI::unbroken);
    }

    /**
     * Sets the return home button to match what the layout can do now.  Only the cheap half of the question is asked,
     * on a worker, not the event thread (OB-192).
     */
    public void refreshReturnHomeButton()
    {
        // repaintAutoLocList can run while the window is still being built, before the buttons exist
        if (this.controls.returnHomeButton == null) return;

        // Asked, not built: after Unload getAutoLayout built an empty railway that hasAutoLayout answered yes about
        Layout layout = this.ui.getModel() == null ? null : this.ui.getModel().getAutoLayoutIfLoaded();

        if (layout == null)
        {
            disable(I18n.t("autosetup.ui.whyNoLayout"));
            return;
        }

        if (this.ui.isAutonomyBusy())
        {
            // Said outright, not left to the previous reason
            disable(describeStagingOutcome(HomeStaging.Outcome.LOCOMOTIVES_RUNNING, null));
            return;
        }

        // Not "no trains", which is only what follows from it (OB-680)
        if (!layout.isValid())
        {
            disable(whyTheRailwayIsInvalid(layout));
            return;
        }

        // All answered here, on the event thread, as none costs a monitor; only the last question goes to a worker
        askForReturnHomeTriage(layout);
    }

    /**
     * What is wrong with a railway its loader refused, each reason without its own "Auto layout error: " (OB-680).  The
     * first three, one that quotes long data without its middle: the log has them all, and a message must fit the screen.
     */
    public static String whyTheRailwayIsInvalid(Layout railway)
    {
        String[] reasons = railway.getInvalidReason().replace(I18n.f("autolayout.errorGenericWithMessage", ""), "").split("\n");
        String said = java.util.Arrays.stream(reasons).limit(3)
            .map(reason -> reason.replaceAll("^(.{150}).{10,}(.{150})$", "$1 ... $2"))
            .collect(Collectors.joining("\n"));

        if (reasons.length > 3) said += "\n" + I18n.f("autolayout.ui.moreErrorsInTheLog", reasons.length - 3);

        return I18n.f("autolayout.ui.errorLayoutStateInvalidRevalidateJson", said);
    }

    /** Puts one worker on "is there anything to send home" unless one is on it, coalesced (`CoalescedWorker`). */
    private void askForReturnHomeTriage(final Layout railway)
    {
        this.returnHomeTriageSubject = railway;

        this.returnHomeTriageDirty.set(true);

        CoalescedWorker.ask(this.returnHomeTriageInFlight, this.returnHomeTriageDirty, this.ReturnHomeTriageRenderer,
            this::workOutReturnHomeTriage, this::settle, () ->
            {
                if (this.returnHomeTriageSubject != null) askForReturnHomeTriage(this.returnHomeTriageSubject);
            });
    }

    /** One pass: asks the railway off the event thread and sends the answer back to be painted. */
    private void workOutReturnHomeTriage()
    {
        Layout asked = this.returnHomeTriageSubject;

        if (asked == null) return;

        HomeStaging.Outcome answer;
        List<Locomotive> pausedAway = new ArrayList<>();

        try
        {
            answer = asked.triageReturnToHome(pausedAway);
        }
        catch (RuntimeException replaced)
        {
            // The layout is being rebuilt; the next ask catches up.  Not logged: this runs on every arrival.
            return;
        }

        // Discarded if the railway moved on: parseAuto replaces the Layout wholesale
        if (asked != this.returnHomeTriageSubject) return;

        this.returnHomeTriagePausedAway = pausedAway;
        this.returnHomeTriage = answer;

        SwingUtilities.invokeLater(() -> paintReturnHomeFromTheAnswer(asked));
    }

    /** Puts the worker's answer on the button, on the event thread, asking the guards again: a run may have started. */
    private void paintReturnHomeFromTheAnswer(Layout asked)
    {
        if (this.controls.returnHomeButton == null) return;

        // Asked, not built
        if (this.ui.getModel() == null || this.ui.getModel().getAutoLayoutIfLoaded() != asked) return;

        if (this.ui.isAutonomyBusy() || run().startPending)
        {
            disable(describeStagingOutcome(HomeStaging.Outcome.LOCOMOTIVES_RUNNING, null));
            return;
        }

        if (!asked.isValid())
        {
            disable(whyTheRailwayIsInvalid(asked));
            return;
        }

        HomeStaging.Outcome nothingToDo = this.returnHomeTriage;

        this.controls.returnHomeButton.setEnabled(nothingToDo == null);

        // Says why it is unavailable; wrapped (MT-756), as a reason can name many trains
        tip(nothingToDo == null ? null
            : describeStagingOutcome(nothingToDo, this.returnHomeTriagePausedAway));
    }

    /** The triage's monitor: this controller's own object, never the `Layout` monitor a dispatch holds (OB-192). */
    @Override
    protected Object settledLock()
    {
        return this.returnHomeTriageSettled;
    }

    /** The triage is outstanding while a worker is on it or an ask has not been picked up. */
    @Override
    protected boolean outstanding()
    {
        return this.returnHomeTriageInFlight.get() || this.returnHomeTriageDirty.get();
    }

    @Override
    protected void giveUp()
    {
        this.returnHomeTriageInFlight.set(false);
    }

    /** Return Home's right-click menu: Run Trains to Their Homes, then Place All Trains at Their Homes (FR-129). */
    JPopupMenu buildReturnHomeMenu()
    {
        JPopupMenu menu = new JPopupMenu();

        // The button's own state and tooltip, so the item can never offer what the button refuses (FR-129)
        JMenuItem run = new JMenuItem(I18n.t("autolayout.ui.menuRunTrainsToTheirHomes"));

        org.traincontrol.gui.util.ControlHints.showShortcut(run, this.ui.shortcutKeys("return locomotives home"));
        run.setEnabled(this.ui.isReturnHomeOffered());
        run.setToolTipText(this.ui.whyReturnHomeIsNotOffered());
        run.addActionListener(e -> requestReturnToHome());

        menu.add(run);

        String why = whyTheTrainsCannotBePlacedAtTheirHomes();

        AutonomySession session = this.ui.canUseAutonomy() ? this.ui.getAutonomySession() : null;

        int homes = session == null ? 0 : session.trains().homesToPlace().size();

        JMenuItem place = new JMenuItem(I18n.f("autolayout.ui.menuPlaceEveryTrainAtHome", homes));

        place.setEnabled(why == null);
        place.setToolTipText(TooltipText.wrapped(why == null
            ? I18n.f("autosetup.ui.tipPlaceEveryTrainAtHome", homes) : why));
        place.addActionListener(e -> placeEveryTrainAtItsHome());

        menu.add(place);

        return menu;
    }

    /** Why the trains cannot be put on their homes now, or null (FR-129): the one question behind the menu item. */
    public String whyTheTrainsCannotBePlacedAtTheirHomes()
    {
        String unavailable = this.ui.whyAutonomyIsUnavailable();

        if (unavailable != null) return unavailable;

        if (this.ui.anEditorIsOpenOrOnItsWay()) return I18n.t("autosetup.ui.menuEditorOpen");

        if (this.ui.diagramRefreshUnderWay()) return I18n.t("autosetup.ui.errorDiagramRefreshing");

        if (this.ui.aRunHoldsTheSetup()) return I18n.t("ui.main.tooltip.placeAtHomesWhileRunning");

        if (!this.ui.isLocalLayout()) return I18n.t("layout.ui.errorEditingOnlySupportedForLocalFiles");

        AutonomySession session = this.ui.getAutonomySession();

        if (session == null)
        {
            return this.ui.sayWhyAutonomyEditorCannotOpen(this.ui.whyTheSetupCannotBeRead() != null
                ? "autosetup.ui.errorSetupUnreadable" : "autosetup.ui.errorNoSetupToEdit");
        }

        return session.trains().homesToPlace().isEmpty() ? I18n.t("autosetup.ui.infoNoHomesToPlace") : null;
    }

    private JPopupMenu popup;

    public JPopupMenu popup()
    {
        return this.popup;
    }

    public void installMenu(javax.swing.JButton button)
    {
        button.addMouseListener(OnMouse.pressed(e ->
        {
            if (!SwingUtilities.isRightMouseButton(e)) return;

            this.popup = buildReturnHomeMenu();

            // A button that is not on screen has nowhere to open it
            if (button.isShowing()) this.popup.show(button, e.getX(), e.getY());
        }));
    }

    /** Puts every train on its home after the user confirms moving the real ones by hand; the guard is asked again (FR-129). */
    private void placeEveryTrainAtItsHome()
    {
        String why = whyTheTrainsCannotBePlacedAtTheirHomes();

        if (why != null)
        {
            JOptionPane.showMessageDialog(this.ui.frame(), why);

            return;
        }

        this.ui.placeEveryTrainAtHomeByHand("autolayout.ui.confirmPlaceEveryTrainAtHomeByHand",
            this::whyTheTrainsCannotBePlacedAtTheirHomes, said -> this.ui.getModel().log(said));
    }

    /** Puts a turning mark on a button or takes it off; returns the timer turning it, or null.  One turning is kept. */
    public javax.swing.Timer turningMark(javax.swing.JButton button, javax.swing.Timer timer, boolean on, Runnable alsoRepaint)
    {
        if (!on)
        {
            if (timer != null) timer.stop();

            // Only when shown: setting no icon over none still tells the strip's listener, which lays the strip out
            // again on every sensor event.
            if (button.getIcon() != null) button.setIcon(null);
            if (button.getDisabledIcon() != null) button.setDisabledIcon(null);

            return null;
        }

        if (timer != null) return timer;

        final TurningArc arc
            = new TurningArc(Math.max(10, button.getFontMetrics(button.getFont()).getAscent()));

        button.setIcon(arc);
        button.setDisabledIcon(arc);

        timer = new javax.swing.Timer(60, e ->
        {
            if (!this.ui.isDisplayable())
            {
                ((javax.swing.Timer) e.getSource()).stop();

                return;
            }

            arc.advance();

            button.repaint();

            if (alsoRepaint != null) alsoRepaint.run();
        });

        timer.start();

        return timer;
    }

    /** Grays the Return Home button and says why (a stale reason is worse than none). */
    public void disable(String reason)
    {
        this.controls.returnHomeButton.setEnabled(false);
        tip(reason);
    }

    /** The plain sentence behind Return Home's tooltip, for Control+H's log line; null while it is offered. */
    private String reason;

    public String reason()
    {
        return this.reason;
    }

    /** Return Home's tooltip: why it is not offered, or with `why` null what it does. */
    private void tip(String why)
    {
        this.reason = why;
        // HTML breaks no line inside a word, so long data quoted without a space gets some
        this.controls.returnHomeButton.setToolTipText(TooltipText.wrapped(why != null
            ? why.replaceAll("\\S{40}(?=\\S)", "$0 ") : I18n.t("ui.main.tooltip.returnHome")));
    }

    /**
     * Shared by the triage and the full plan, so one situation is described one way.  `blocked` may be null; only
     * IMPOSSIBLE and POSITION_AMBIGUOUS carry any.
     */
    public String describeStagingOutcome(HomeStaging.Outcome outcome, List<Locomotive> blocked)
    {
        return describeStagingOutcome(outcome, blocked, name -> name);
    }

    /** The same, each name as `shown` gives it; plain for the tooltip and Control+H's log line. */
    private String describeStagingOutcome(HomeStaging.Outcome outcome, List<Locomotive> blocked,
        UnaryOperator<String> shown)
    {
        switch (outcome)
        {
            case ALREADY_HOME:
                return I18n.t("autolayout.ui.infoAllLocomotivesAlreadyHome");

            // The trains that are away and paused, named, and how to set them going (OB-355): not "already home"
            case PAUSED_AWAY:
                return I18n.f("autolayout.ui.infoAwayLocomotivesPaused", namesOf(blocked, shown));

            case NO_LOCOMOTIVES:
                return I18n.t("autolayout.ui.errorNoLocomotivesOnGraph");

            case NO_HOMES:
                return I18n.t("autolayout.ui.errorNoHomeStations");

            case LOCOMOTIVES_RUNNING:
                // The button is named by pulling its own label in
                return I18n.f("autolayout.ui.errorReturnHomeTrainsMoving",
                    I18n.t("ui.main.gracefulStop"));

            case IMPOSSIBLE:
                return I18n.f("autolayout.ui.errorCannotReachHome", namesOf(blocked, shown));

            // Its own sentence: a plan almost certainly exists but nobody can say where the train is
            case POSITION_AMBIGUOUS:
                return I18n.f("autolayout.ui.errorLocomotivePositionAmbiguous", namesOf(blocked, shown));

            default:
                return I18n.t("autolayout.ui.errorNoReturnPlanFound");
        }
    }

    /**
     * The blocked locomotives, a line for each reason, with the station each could not reach (OB-206), or the locomotive
     * alone when no home is named.
     */
    private List<String> namesWithHomes(HomeStaging.Plan plan)
    {
        final UnaryOperator<String> shown = WrappingOptionPaneUI::unbroken;

        java.util.Map<Locomotive, Point> homes =
            this.ui.getModel() != null && this.ui.getModel().hasAutoLayout()
                ? this.ui.getModel().getAutoLayout().getHomeStations() : null;

        List<String> named = new ArrayList<>();

        for (Locomotive l : plan.getBlocked())
        {
            Point home = homes == null ? null : homes.get(l);

            String name = home == null ? shown.apply(l.getName())
                : I18n.f("autolayout.ui.locomotiveAndHome", shown.apply(l.getName()), shown.apply(stationName(home)));

            for (String why : plan.getReasons().get(l)) named.add(HomeStaging.Plan.line(l, name, why).trim());
        }

        return named;
    }

    /** What to call a home station in a sentence: the base name, as the copy's name carries the arrival side. */
    private String stationName(Point home)
    {
        AutonomySession session = this.ui.getAutonomySession();

        return session == null || session.getStationIndex() == null
            ? home.getName() : session.getStationIndex().describe(home);
    }

    private String namesOf(List<Locomotive> blocked, UnaryOperator<String> shown)
    {
        return blocked == null ? ""
            : blocked.stream().map(l -> shown.apply(l.getName())).collect(Collectors.joining(", "));
    }
}
