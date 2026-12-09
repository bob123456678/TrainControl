package org.traincontrol.gui.autonomy;

import java.awt.FlowLayout;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.gui.AutonomyConfigurationsPanel;
import org.traincontrol.gui.EditorWindows;
import org.traincontrol.gui.LayoutLabel;
import org.traincontrol.gui.util.OnMouse;
import org.traincontrol.gui.widgets.HandPointer;
import org.traincontrol.util.I18n;

/**
 * The one autonomy control the track diagram tab has: whether the overlay is drawn, a single checkbox so nothing here
 * can be pressed by accident while operating trains.  A strip above the diagram, a sibling of the scroll pane (OB-148).
 *
 * @author Adam
 */
public class AutonomyOverlayToggle extends JPanel
{
    /** What the overlay strip asks of the main window; each member is documented where `TrainControlUI` implements it. */
    public interface Main
    {
        boolean autonomyHasErrors();
        EditorWindows editorWindows();
        org.traincontrol.gui.layout.DiagramMonitorDriver getDiagramMonitorDriver();
        org.traincontrol.gui.layout.DiagramTileRegistry getDiagramTileRegistry();
        boolean isGracefulStopPending();
        void openAutonomyEditorIfItCan();
        void showStaticAutonomyLayer(boolean show);
        java.util.Set<TileGraph.TileKey> washedSquares();
    }
    private final Main ui;
    private final JCheckBox show = new JCheckBox(I18n.t("autosetup.ui.chkShowAutonomy"), true);

    // What the strip looks like on a page autonomy has been told to ignore
    public static final Color EXCLUDED_BACKGROUND = new Color(255, 232, 232);
    private static final Color EXCLUDED_TEXT = new Color(170, 0, 0);

    /**
     * How many things the checks have to say about the setup, and a way straight to the first of them.  Here, not on a
     * tab, because a setup's problem is true whichever page is shown.  Silent when there is nothing to say.
     */
    private final JLabel findings = new JLabel();

    // Shown in the checkbox's place on a page autonomy has been told to ignore
    private final JLabel left_out = new JLabel(I18n.t("autosetup.ui.labelPageLeftOut"));

    /**
     * Said while the setup has changes the railway has not taken yet: an edit made as a run started, or one that leaves
     * the setup unable to build.  The tooltip says when they apply.
     */
    private final JLabel waiting = new JLabel(I18n.t("autosetup.ui.labelSetupNotApplied"));

    // whether the setup has changes the railway has not taken
    private boolean setupWaiting;

    /**
     * Starting and stopping autonomy, where the trains are.  A copy: it carries no opinion about when autonomy may run
     * (a dozen answers live in the main window) and shows what the real button is: its words, color and availability.
     */
    private final JButton run = new JButton();

    /** Whichever real button this is standing in for, or null when neither is available (nothing is drawn). */
    private AbstractButton source;

    private AbstractButton start;
    private AbstractButton stop;

    /** @param ui the main window, whose monitor driver the checkbox switches */
    public AutonomyOverlayToggle(Main ui)
    {
        super(new BorderLayout());

        this.ui = ui;

        // Opaque, the white of the diagram beneath: a transparent strip left the old ticked pixels on screen after
        // unticking.
        setOpaque(true);
        setBackground(Color.WHITE);

        // Toggling only stops the DRAWING, so switching back on shows the current state at once.
        show.setFocusable(false);

        // Opaque and painting its own white: an opaque strip alone was not enough.
        show.setOpaque(true);
        show.setBackground(Color.WHITE);

        show.addActionListener(e ->
        {
            apply();

            // and paint the new state, rather than trusting that something else will
            show.repaint();
        });

        // Checkbox and count to the left, the run button hard right, as the window's own toolbars do
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.setOpaque(false);
        left.add(show);

        // Red, and a way out of it: a page left out of autonomy is why nothing on it has stations, arrows or trains,
        // and the setting lives three menus deep.
        left_out.setFont(AutonomyBanner.MESSAGE_FONT);
        left_out.setForeground(EXCLUDED_TEXT);
        left_out.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));
        left_out.setVisible(false);
        left_out.setCursor(HandPointer.cursor());
        left_out.setToolTipText(I18n.t("autosetup.ui.tooltipPageLeftOut"));

        left_out.addMouseListener(OnMouse.clicked(e ->
        {
            // Straight to the editor, not the Pages menu: there is no entry for disabled pages.
            ui.openAutonomyEditorIfItCan();
        }));

        left.add(left_out);

        // The banner's own font: two sizes would read as two unrelated notices stacked by accident.
        findings.setFont(AutonomyBanner.MESSAGE_FONT);
        findings.setCursor(HandPointer.cursor());
        findings.setVisible(false);
        findings.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 0));

        findings.addMouseListener(OnMouse.clicked(e -> ui.editorWindows().openAutonomyEditor(firstFinding)));

        left.add(findings);

        // THE SETUP NOT YET APPLIED, in the warnings' amber: worth knowing, and not a fault
        waiting.setFont(AutonomyBanner.MESSAGE_FONT);
        waiting.setForeground(new Color(150, 95, 0));
        waiting.setToolTipText(I18n.t("autosetup.ui.tooltipSetupNotApplied"));
        waiting.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 0));
        waiting.setVisible(false);

        left.add(waiting);

        add(left, BorderLayout.WEST);

        // A copy of the main window's Start button, not a second implementation: pressing this presses that one.
        run.setFocusable(false);
        run.setVisible(false);
        run.setMargin(BUTTON_MARGIN);
        run.addActionListener(e ->
        {
            // Fixing is not starting: this one goes to the editor, at the first thing found, exactly
            // as the count beside it does.
            if (fixing)
            {
                ui.editorWindows().openAutonomyEditor(firstFinding);
                return;
            }

            if (source != null) source.doClick();
        });

        // None at the sides: the box starts where the diagram does (OB-521) and the run button ends there (OB-473).
        setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        right.setOpaque(false);
        right.add(run);

        add(right, BorderLayout.EAST);

        // Belt and braces over show.setFocusable(false) above: this strip sits inside the main window,
        // where bare key presses drive locomotives, so nothing in it may hold the keyboard.
        AutonomyConfigurationsPanel.unfocusable(this);
    }

    /** Sets the checkbox, which also applies it; used when a configuration loads successfully. */
    public void setSelected(boolean selected)
    {
        show.setSelected(selected);
        apply();
    }

    /** Which real button this strip stands in for, if either. */
    public enum RunButton
    {
        /** Nothing to offer - no setup loaded, or this page is not part of it. */
        HIDDEN,

        /** Autonomy can be started. */
        START,

        /** Autonomy is running and can be stopped. */
        STOP,

        /** A stop has been asked for and the trains are still finishing: shown, but grayed. */
        STOP_PENDING
    }

    /**
     * What the strip should be showing, as a rule rather than a side effect, extracted so it can be exercised without a
     * window (OB-143).  STOP_PENDING only when a stop is genuinely pending (`isGracefulStopPending`).
     *
     * @param loaded whether a setup is loaded
     * @param excluded whether the page on screen is left out of it
     * @param stopEnabled whether the real Graceful Stop is enabled
     * @param startEnabled whether the real Start is enabled
     * @param stopPending whether a graceful stop is still being carried out
     * @return what to show
     */
    public static RunButton runButtonFor(boolean loaded, boolean excluded, boolean stopEnabled,
        boolean startEnabled, boolean stopPending)
    {
        if (!loaded || excluded) return RunButton.HIDDEN;

        // Stop wins when both are: once autonomy is running, stopping is the only thing left to offer.
        if (stopEnabled) return RunButton.STOP;

        if (startEnabled) return RunButton.START;

        return stopPending ? RunButton.STOP_PENDING : RunButton.HIDDEN;
    }

    /** Tells the strip which buttons it is standing in for: the main window's Start and its Graceful Stop. */
    public void bindRunButtons(AbstractButton start, AbstractButton stop)
    {
        this.start = start;
        this.stop = stop;

        syncRun();
    }

    /** Matches the copy to whichever real button is available; stop wins when both are. */
    public final void syncRun()
    {
        // Posted to the event thread when it is not already there: several callers run inside autonomy's own threads.
        if (!SwingUtilities.isEventDispatchThread())
        {
            SwingUtilities.invokeLater(() -> syncRun());
            return;
        }

        RunButton showing = runButtonFor(loaded, excluded,
            stop != null && stop.isEnabled(),
            start != null && start.isEnabled(),
            ui != null && ui.isGracefulStopPending());

        source = showing == RunButton.START ? start
            : showing == RunButton.STOP || showing == RunButton.STOP_PENDING ? stop : null;

        // Fix it rather than Start, when starting would be refused (OB-090).  Against START only: Stop keeps winning
        // while trains run.  The guard's own question, hasErrors(), not a count: it also covers a graph that will not
        // build.  lastTotalErrors is read only when there is no window to ask.
        boolean broken = ui != null ? ui.autonomyHasErrors() : lastTotalErrors > 0;

        fixing = source != null && source == start && broken;

        // The band's color follows this, and errors appear and go without anything else about the strip moving.
        paintState();

        if (source == null)
        {
            run.setVisible(false);
            revalidate();
            repaint();

            return;
        }

        run.setText(fixing ? I18n.t("autosetup.ui.btnFixSetup") : source.getText());

        run.setToolTipText(fixing
            ? I18n.t("autosetup.ui.tooltipFixSetup") : source.getToolTipText());

        run.setFont(source.getFont());

        // The turning mark, whichever button this stands in for: Start's own, grayed too during the coast-down
        // (OB-309).
        javax.swing.Icon mark = start != null ? start.getIcon() : null;

        run.setIcon(mark);
        run.setDisabledIcon(mark);

        // White, with the strip behind it carrying the color (MT-173).
        run.setBackground(fixing ? Color.WHITE : source.getBackground());

        // The page's own button height (OB-313), not the checkbox's: its font follows display scaling.
        holdToButtonHeight(run);

        // Grayed, not gone, while the stop it carries is being carried out (OB-143): requestStopAutonomy throws "stop
        // already issued" at this moment, so refusing the click says it without a dialog.
        run.setEnabled(showing != RunButton.STOP_PENDING);

        run.setVisible(true);

        revalidate();
        repaint();
    }

    /** Repaints the strip's button while it carries the turning mark, each step of the mark. */
    public void repaintRunningMark()
    {
        if (run.isVisible() && run.getIcon() != null) run.repaint();
    }

    /** Whether the strip's button is showing that something runs (OB-309). */
    public boolean isShowingSomethingRuns()
    {
        return run.isVisible() && run.getIcon() != null;
    }

    /** Whether the turning mark fits inside the strip's button, which is held to the checkbox's height. */
    public boolean runningMarkFits()
    {
        Insets in = run.getInsets();

        return run.getIcon() != null
            && run.getIcon().getIconHeight() <= run.getPreferredSize().height - in.top - in.bottom;
    }

    /**
     * Sizes another button exactly as the Start button in this strip is sized, so the banner's Load button and the
     * Start that replaces it look the same: font (OB-391), height (`BUTTON_HEIGHT`) and insets.  Re-applied whenever
     * the text changes.
     */
    public void styleAsRunButton(AbstractButton button)
    {
        if (button == null) return;

        button.setFont(start != null ? start.getFont() : AutonomyConfigurationsPanel.FONT_BOLD);
        button.setMargin(BUTTON_MARGIN);
        holdToButtonHeight(button);
    }

    /** The height of the app's buttons (OB-313): the strip's, the Layout tab's Edit to All, the keyboard's counts. */
    static final int BUTTON_HEIGHT = 24;

    /** Holds a button at {@link #BUTTON_HEIGHT}, as wide as its text asks, held again whenever its text or font change. */
    public static <T extends AbstractButton> T holdToButtonHeight(T button)
    {
        // Cleared first: a preferred size read after setting one is just what was set
        button.setPreferredSize(null);
        button.setPreferredSize(new Dimension(button.getPreferredSize().width, BUTTON_HEIGHT));
        // Removed first, so a button held twice listens once; a language or font swap later must not keep this width
        for (String change : new String[] {"text", "font"})
        {
            button.removePropertyChangeListener(change, REHOLD);
            button.addPropertyChangeListener(change, REHOLD);
        }
        return button;
    }

    private static final java.beans.PropertyChangeListener REHOLD = e -> holdToButtonHeight((AbstractButton) e.getSource());

    /** The padding round a strip button's text: two above and below, ten at the sides (OB-313). */
    private static final Insets BUTTON_MARGIN = new Insets(2, 10, 2, 10);

    /** The square the count leads to: the first thing the checks found, errors before warnings. */
    private TileGraph.TileKey firstFinding;

    /** Whether the run button is currently offering to fix the setup rather than to start it. */
    private boolean fixing;

    /** The strip's fill while the setup has something that must be dealt with: light yellow, so black text reads. */
    private static final Color FIX_BACKGROUND = new Color(255, 248, 205);

    /** Shows what the checks currently say; `first` is the square to open when the count is clicked, or null. */
    public void setFindings(int pageErrors, int pageWarnings, int totalErrors, int totalWarnings,
        TileGraph.TileKey first)
    {
        firstFinding = first;

        // Remembered, so that the banner appearing or going can re-decide whether to show this without
        // the count having to be recomputed and handed over again
        lastPageErrors = pageErrors;
        lastPageWarnings = pageWarnings;
        lastTotalErrors = totalErrors;
        lastTotalWarnings = totalWarnings;

        // The run button turns on the error count, so it is re-decided here: errors appear and go without either button
        // moving.
        syncRun();

        if (totalErrors + totalWarnings == 0)
        {
            findings.setVisible(false);
            return;
        }

        // Nothing on a page autonomy takes no notice of: the number would be about a setup this page is not part of.
        if (excluded)
        {
            findings.setVisible(false);
            return;
        }

        // Nor underneath a banner already saying the same thing in words.
        if (bannerShowing)
        {
            findings.setVisible(false);
            return;
        }

        // Red whenever there is an error anywhere: one error stops the whole setup running.
        findings.setForeground(totalErrors > 0 ? new Color(170, 0, 0) : new Color(150, 95, 0));

        // Errors and warnings said separately when there are errors (OB-090); the page figure is the third number.
        findings.setText(findingsCountText(totalErrors, totalWarnings, totalErrors > 0 ? pageErrors + pageWarnings : pageWarnings));
        findings.setToolTipText(I18n.t("autosetup.ui.tooltipFindings"));
        findings.setVisible(true);
    }

    /**
     * The strip's count, in words that agree with each number ("1 warnings" read wrong, as "1 things" did): "2 errors,
     * 1 warning - 1 on this page", or without the errors where there are none.  `onThisPage` is how many of the ones
     * counted are on the page shown.
     */
    public static String findingsCountText(int errors, int warnings, int onThisPage)
    {
        // In the language's own forms: Polish has one for 2 to 4, French counts 0 with the singular
        String warned = I18n.f("autosetup.ui.countWarnings" + I18n.countForm(warnings), warnings);
        String here = I18n.f("autosetup.ui.countOnThisPage", onThisPage);

        if (errors <= 0) return I18n.f("autosetup.ui.labelFindingsCount", warned, here);

        String erred = I18n.f("autosetup.ui.countErrors" + I18n.countForm(errors), errors);

        return I18n.f("autosetup.ui.labelFindingsCountErrors", erred, warned, here);
    }

    /**
     * Whether a configuration is actually running.  The strip exists before one does; the controls here are about a
     * loaded setup and would invite clicks that do nothing.
     */
    public void setLoaded(boolean loaded)
    {
        this.loaded = loaded;

        show.setVisible(loaded && !excluded);

        // Said whether or not anything is loaded, stacked under the banner; an empty red band is what to avoid.
        left_out.setVisible(excluded);

        // The findings count deliberately survives: it is how somebody finds out why a setup will not load.
        run.setVisible(loaded);

        if (loaded) syncRun();

        revalidate();
        repaint();
    }

    // whether a configuration is loaded and running
    private boolean loaded = true;

    /**
     * Says the page is left out of autonomy, in place of the controls that would act on it.  The checkbox goes rather
     * than being grayed: an unticked box invites a tick that visibly does nothing.  The run button stays.
     */
    public void setPageExcluded(boolean excluded)
    {
        this.excluded = excluded;

        show.setVisible(loaded && !excluded);

        // Said whether or not anything is loaded, stacked under the banner; an empty red band is what to avoid.
        left_out.setVisible(excluded);

        if (excluded) findings.setVisible(false);

        // and the setup notice with it: the strip on a page left out says that, and only that
        waiting.setVisible(setupWaiting && !excluded);

        paintState();

        // No Start button on a page autonomy takes no notice of: offered from a red strip saying this page is left out,
        // it reads as an offer to run this page.
        syncRun();
    }

    /** Says, or stops saying, that the setup has changes the railway has not taken yet - see `waiting`. */
    public void setSetupWaiting(boolean newer)
    {
        setupWaiting = newer;

        waiting.setVisible(newer && !excluded);

        paintState();

        revalidate();
        repaint();
    }

    /** Whether the strip is saying the setup has changes the railway has not taken yet. */
    public boolean isSetupWaitingShown()
    {
        return waiting.isVisible();
    }

    /**
     * The strip itself goes when it has nothing in it (MT-219).  Asked of the children rather than the state, so a
     * fourth copy of "is there anything worth showing" cannot drift.
     */
    private void hideIfEmpty()
    {
        boolean anything = show.isVisible() || left_out.isVisible()
            || findings.isVisible() || run.isVisible() || waiting.isVisible();

        if (isVisible() == anything) return;

        setVisible(anything);

        revalidate();
        repaint();
    }

    /** Colors the strip for the state it is in. */
    private void paintState()
    {
        hideIfEmpty();

        // Excluded wins; the two cannot both be true (an excluded page shows no run button), but the order is explicit.
        Color background = excluded ? EXCLUDED_BACKGROUND : fixing ? FIX_BACKGROUND : Color.WHITE;

        setBackground(background);

        // The checkbox paints its own square, so it has to be told as well or it keeps the old color
        show.setBackground(background);

        repaint();
    }

    // whether the page being shown is one autonomy has been told to ignore
    private boolean excluded;

    // whether the banner above this strip is currently saying something
    private boolean bannerShowing;

    private int lastPageErrors;
    private int lastPageWarnings;
    private int lastTotalErrors;
    private int lastTotalWarnings;

    /** Tells the strip whether the banner above it is saying anything. */
    public void setBannerShowing(boolean showing)
    {
        if (this.bannerShowing == showing) return;

        this.bannerShowing = showing;

        // Re-decided from what was last worked out, so that the count comes back when the banner goes
        setFindings(lastPageErrors, lastPageWarnings, lastTotalErrors, lastTotalWarnings, firstFinding);
    }

    /**
     * Deliberately NOT called isShowing(): that name belongs to java.awt.Component, and JComponent.paintImmediately
     * begins with `if (!isShowing()) return`, so unticking the box froze the strip's repainting altogether.
     */
    public boolean isOverlayShown()
    {
        return show.isSelected();
    }

    private void apply()
    {
        ui.getDiagramMonitorDriver().setEnabled(show.isSelected());

        // Monitoring only paints while trains move, so also switch the static layer (stations, restricted track), or
        // the checkbox does nothing before a run.
        ui.showStaticAutonomyLayer(show.isSelected());

        // The trains' lines and the fade under them are drawn by their squares, which ask this box as they paint; a
        // square with no autonomy mark is not redrawn by the layer above (OB-496).
        for (TileGraph.TileKey square : ui.washedSquares())
        {
            for (LayoutLabel label : ui.getDiagramTileRegistry().labelsFor(square)) label.repaint();
        }
    }
}
