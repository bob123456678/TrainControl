package org.traincontrol.gui.autonomy;

import java.awt.Dimension;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.GroupLayout;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.LayoutStyle;
import javax.swing.SwingUtilities;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.Route;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.util.I18n;

/**
 * The Auto tab's settings: loading every control from the railway, and the handler each control calls when it is let
 * go, which writes the setting or, while a run holds the setup, refuses and puts the tab back.  The controls are the
 * window's, reached through its accessors; every field stays on `TrainControlUI`.
 */
public final class AutonomySettingsTab
{
    /** What the Autonomy settings tab asks of the main window; each member is documented where `TrainControlUI` implements it. */
    public interface Main
    {
        void applyAutoRouteListSelections();
        AutonomySession autonomySession();
        AutonomySession getAutonomySession();
        org.traincontrol.model.ViewListener getModel();
        boolean isAutoLayoutRunning();
        void refreshActivateRoutesControls();
        boolean refuseWhileARunHoldsTheSetup(java.awt.Component source);
        boolean refuseWhileARunHoldsTheSetup(java.awt.Component source, Runnable putBack);
        String whyNonAtomicRoutesAreRefused();
    }
    private final TrainControlUI ui;

    /** Set while the routing dropdown is put back by us, so its ActionEvent does not re-enter the listener. */
    private boolean restoringRoutingLogic = false;

    /** The order the routing rules are offered in, which is also the index the dropdown speaks. */
    static final Layout.PathPreference[] ROUTING_ORDER =
    {
        Layout.PathPreference.RANDOM,
        Layout.PathPreference.RANDOM_ANY_STATION,
        Layout.PathPreference.FEWEST_STATIONS,
        Layout.PathPreference.MOST_STATIONS,
        Layout.PathPreference.SHORTEST_LENGTH,
        Layout.PathPreference.LONGEST_LENGTH,
        Layout.PathPreference.FEWEST_POINTS,
        Layout.PathPreference.MOST_POINTS,
        Layout.PathPreference.LEAST_RECENTLY_VISITED,
        Layout.PathPreference.BALANCED_PRIORITY
    };

    /** Whether this session has already carried the pre-3.0.0 routing preference across; the state cannot say. */
    private boolean pathPreferenceCarried = false;

    public AutonomySettingsTab(TrainControlUI ui)
    {
        this.ui = ui;
    }

    /**
     * The route list, let go: arms the routes picked for autonomy, or puts the picks back when a run holds the setup.
     */
    public void autoRouteListMouseReleased(MouseEvent evt)
    {
        if (ControlHints.onAGreyedControl(evt)) return;

        SwingUtilities.invokeLater(() ->
            {
                if (this.ui.getModel().hasAutoLayout())
                {
                    if (!this.ui.refuseWhileARunHoldsTheSetup(this.ui, this.ui::applyAutoRouteListSelections))
                    {
                        // Collect IDs of all selected routes
                        List<Integer> activateRouteIDs = new ArrayList<>();

                        for (Route r:  this.ui.autoRouteList().getSelectedValuesList()) activateRouteIDs.add(r.getId());

                        // Push back into the model
                        this.ui.getModel().getAutoLayout().setActivateRouteIDs(activateRouteIDs);
                        this.ui.getModel().applyAutonomyRouteActivations();
                        this.ui.routeListPanel().refreshRouteList();
                    }
                }
            });
    }

    /**
     * Activate Routes, let go: switches arming the picked routes on or off, unless a run holds the setup.
     */
    public void toggleSpecifiedRoutesMouseReleased(MouseEvent evt)
    {
        if (ControlHints.onAGreyedControl(evt)) return;

        SwingUtilities.invokeLater(() ->
            {
                if (!this.ui.refuseWhileARunHoldsTheSetup(this.ui))
                {
                    this.ui.getModel().getAutoLayout().setActivateRoutes(!this.ui.getModel().getAutoLayout().isActivateRoutes());
                    this.ui.getModel().applyAutonomyRouteActivations();
                }

                this.ui.toggleSpecifiedRoutes().setSelected(this.ui.getModel().getAutoLayout().isActivateRoutes());

                this.ui.refreshActivateRoutesControls();
            });
    }

    /** A setting written from its control; an exception refuses it, and its message is shown. */
    private interface Setting
    {
        void write() throws Exception;
    }

    /**
     * A setting's control, let go: a grayed control, or a write that fails, puts the tab back from the railway, and
     * nothing is written while a run holds the setup.
     */
    private void letGo(MouseEvent evt, Setting setting)
    {
        if (ControlHints.onAGreyedControl(evt))
        {
            loadAutoLayoutSettings();
            return;
        }

        if (this.ui.isAutoLayoutRunning()) return;

        try
        {
            setting.write();
        }
        catch (Exception e)
        {
            JOptionPane.showMessageDialog(this.ui, e.getMessage());
            loadAutoLayoutSettings();
        }
    }

    /** A setting written to the railway from its control's value, refused as a `Setting` is. */
    private interface ValueSetting<T>
    {
        void write(Layout auto, T value) throws Exception;
    }

    /** A slider, let go: `letGo` writing its value. */
    private void letGo(MouseEvent evt, JSlider slider, ValueSetting<Integer> setting)
    {
        letGo(evt, () -> setting.write(this.ui.getModel().getAutoLayout(), slider.getValue()));
    }

    /** A box, let go: `letGo` writing whether it is ticked. */
    private void letGo(MouseEvent evt, JCheckBox box, ValueSetting<Boolean> setting)
    {
        letGo(evt, () -> setting.write(this.ui.getModel().getAutoLayout(), box.isSelected()));
    }

    /** The trains-at-once slider, let go. */
    public void maxActiveTrainsMouseReleased(MouseEvent evt)
    {
        letGo(evt, ui.maxActiveTrains(), Layout::setMaxActiveTrains);
    }

    /** The maximum latency slider, let go. */
    public void maximumLatencyMouseReleased(MouseEvent evt)
    {
        letGo(evt, () ->
        {
            this.ui.getModel().getAutoLayout().setMaxLatency(this.ui.maximumLatency().getValue());
            this.ui.maximumLatency().setValue(this.ui.getModel().getAutoLayout().getMaxLatency());
        });
    }

    /** The functions-on-departure box, let go. */
    public void turnOnFunctionsOnDepartureMouseReleased(MouseEvent evt)
    {
        letGo(evt, ui.turnOnFunctionsOnDeparture(), Layout::setTurnOnFunctionsOnDeparture);
    }

    /** The functions-off-on-arrival box, let go. */
    public void turnOffFunctionsOnArrivalMouseReleased(MouseEvent evt)
    {
        letGo(evt, ui.turnOffFunctionsOnArrival(), Layout::setTurnOffFunctionsOnArrival);
    }

    /**
     * The atomic routes box, let go: switching it off is refused while the railway lacks the lengths that needs.
     */
    public void atomicRoutesMouseReleased(MouseEvent evt)
    {
        letGo(evt, () ->
        {
            // Only switching OFF can be refused (while lengths are missing); going back to atomic is always safe.
            if (!this.ui.atomicRoutes().isSelected())
            {
                String why = this.ui.whyNonAtomicRoutesAreRefused();

                if (why != null)
                {
                    JOptionPane.showMessageDialog(this.ui, why);

                    // The tick goes back, as every other refusal on this panel puts it; the setting is never
                    // touched.
                    loadAutoLayoutSettings();

                    return;
                }
            }

            this.ui.getModel().getAutoLayout().setAtomicRoutes(this.ui.atomicRoutes().isSelected());
        });
    }

    /** The pre-arrival speed reduction slider, let go. */
    public void preArrivalSpeedReductionMouseReleased(MouseEvent evt)
    {
        letGo(evt, ui.preArrivalSpeedReduction(), (auto, v) -> auto.setPreArrivalSpeedReduction(v / 100.0));
    }

    /** The default speed slider, let go. */
    public void defaultLocSpeedMouseReleased(MouseEvent evt)
    {
        letGo(evt, ui.defaultLocSpeed(), Layout::setDefaultLocSpeed);
    }

    /** The maximum delay slider, let go. */
    public void maxDelayMouseReleased(MouseEvent evt)
    {
        letGo(evt, ui.maxDelay(), Layout::setMaxDelay);
    }

    /** The inactive-minutes slider, let go. */
    public void maxLocInactiveSecondsMouseReleased(MouseEvent evt)
    {
        letGo(evt, ui.maxLocInactiveSeconds(), (auto, v) -> auto.setMaxLocInactiveSeconds(v * 60));
    }

    /** The minimum delay slider, let go. */
    public void minDelayMouseReleased(MouseEvent evt)
    {
        letGo(evt, ui.minDelay(), Layout::setMinDelay);
    }

    /**
     * Two columns at one x on every row, so a caption widens its column, never one slider; one readout width (OB-547).
     */
    public void alignSliders(JPanel box, JComponent[] left, JComponent[] right)
    {
        GroupLayout layout = (GroupLayout) box.getLayout();
        List<JComponent> numbers = new ArrayList<>();
        GroupLayout.ParallelGroup[] columns = {layout.createParallelGroup(GroupLayout.Alignment.LEADING, false),
            layout.createParallelGroup(GroupLayout.Alignment.LEADING, false)};

        for (int at = 0; at < 2; at++)
        {
            for (JComponent c : at == 0 ? left : right)
            {
                // No floor: the routing choice's would be its longest rule.  Sliders fill the column a caption widens
                columns[at].addComponent(c, 0, GroupLayout.DEFAULT_SIZE,
                    c instanceof JSlider ? Short.MAX_VALUE : GroupLayout.DEFAULT_SIZE);
                if (c instanceof JSlider)
                {
                    for (Object n : Collections.list(((JSlider) c).getLabelTable().elements())) numbers.add((JComponent) n);
                }
            }
        }
        layout.setHorizontalGroup(layout.createSequentialGroup().addContainerGap().addGroup(columns[0])
            .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED).addGroup(columns[1]).addGap(25));
        int widest = numbers.stream().mapToInt(n -> n.getPreferredSize().width).max().orElse(0);
        for (JComponent n : numbers)
        {
            n.setPreferredSize(new Dimension(widest, n.getPreferredSize().height));
            n.setSize(n.getPreferredSize());
        }
    }

    /**
     * Loads all current settings into the UI
     */
    public void loadAutoLayoutSettings()
    {
        org.traincontrol.automation.Layout auto = this.ui.getModel().getAutoLayout();

        this.ui.minDelay().setValue(auto.getMinDelay());
        this.ui.maxDelay().setValue(auto.getMaxDelay());
        this.ui.defaultLocSpeed().setValue(auto.getDefaultLocSpeed());
        this.ui.preArrivalSpeedReduction().setValue((int) Math.round(auto.getPreArrivalSpeedReduction() * 100));
        this.ui.maxLocInactiveSeconds().setValue(Double.valueOf(auto.getMaxLocInactiveSeconds() / 60).intValue());
        this.ui.maxActiveTrains().setValue(auto.getMaxActiveTrains());
        // Shown, never chosen: a simulation simulates (FR-267)
        this.ui.simulate().setSelected(auto.isSimulate());
        this.ui.simulate().setEnabled(false);
        this.ui.atomicRoutes().setSelected(auto.isAtomicRoutes());
        this.ui.turnOffFunctionsOnArrival().setSelected(auto.isTurnOffFunctionsOnArrival());
        this.ui.turnOnFunctionsOnDeparture().setSelected(auto.isTurnOnFunctionsOnDeparture());
        this.ui.maximumLatency().setValue(auto.getMaxLatency());

        // The routing rule, pulled from the layout like every other setting here (MT-226), so the control shows the
        // rule of the configuration that runs.
        if (this.ui.algorithmType() != null)
        {
            migrateStoredPathPreference(this.ui.getModel().getAutoLayout());

            // The same restore the refusal uses: the helper holds the flag, so the listener does not run here at all.
            restoreRoutingLogicSelection();
        }        
    }

    /** Puts what the chosen routing rule does onto its control, so ten similar options can be told apart (OB-163). */
    void refreshRoutingLogicTooltip()
    {
        if (this.ui.algorithmType() == null) return;

        String general = I18n.t("ui.main.tooltip.routingLogic");

        int at = this.ui.algorithmType().getSelectedIndex();

        if (at < 0 || at >= ROUTING_ORDER.length)
        {
            ControlHints.setToolTipAtRest(this.ui.algorithmType(), general);

            return;
        }

        // HTML so the two paragraphs wrap.
        ControlHints.setToolTipAtRest(this.ui.algorithmType(), "<html><p width=\"420\">" + general + "<br><br>"
            + I18n.t("autolayout.ui.tooltip.pathPreference" + ROUTING_ORDER[at].name())
            + "</p></html>");
    }

    /** Puts the dropdown back to the rule in force with the flag held, so the listener stays quiet. */
    public void restoreRoutingLogicSelection()
    {
        if (this.ui.algorithmType() == null || this.ui.getModel() == null || !this.ui.getModel().hasAutoLayout()) return;

        Layout.PathPreference now = this.ui.getModel().getAutoLayout().getPathPreference();

        this.restoringRoutingLogic = true;

        try
        {
            for (int at = 0; at < ROUTING_ORDER.length; at++)
            {
                if (ROUTING_ORDER[at] == now)
                {
                    this.ui.algorithmType().setSelectedIndex(at);

                    // Inside the flag the listener is suppressed, so ask for the tooltip here too.
                    refreshRoutingLogicTooltip();

                    return;
                }
            }
        }
        finally
        {
            this.restoringRoutingLogic = false;
        }
    }

    /** Fills in the routing dropdown (MT-226) without touching its layout: a GroupLayout.replace can stop the start. */
    public void mountRoutingLogic()
    {
        final JComboBox<String> algorithmType = this.ui.algorithmType();

        if (algorithmType == null) return;

        // Translated at runtime: the form's English label is not ours to edit.
        if (this.ui.jLabel2() != null)
        {
            this.ui.jLabel2().setText(I18n.t("ui.main.routingLogic"));
            this.ui.jLabel2().setToolTipText(I18n.t("ui.main.tooltip.routingLogic"));
        }

        algorithmType.removeAllItems();

        for (Layout.PathPreference option : ROUTING_ORDER)
        {
            algorithmType.addItem(I18n.t("autolayout.ui.pathPreference" + option.name()));
        }

        // Capped at 230 px, the editor's alignment width.
        Dimension capped = new Dimension(230, algorithmType.getPreferredSize().height);

        algorithmType.setPreferredSize(capped);
        algorithmType.setMaximumSize(capped);

        refreshRoutingLogicTooltip();

        algorithmType.addActionListener(event ->
        {
            // Our own restore, not a person; checked here because setSelectedIndex delivers this synchronously.
            if (this.restoringRoutingLogic) return;

            if (this.ui.getModel() == null || !this.ui.getModel().hasAutoLayout()
                || this.ui.getModel().getAutoLayout() == null) return;

            SwingUtilities.invokeLater(() ->
            {
                if (this.ui.getModel().hasAutoLayout())
                {
                    // Back before the modal message: a rule changed mid-run would leave two in force.
                    if (!this.ui.refuseWhileARunHoldsTheSetup(this.ui, () ->
                        {
                            this.ui.applyAutoRouteListSelections();
                            restoreRoutingLogicSelection();
                        }))
                    {
                        int at = algorithmType.getSelectedIndex();

                        if (at < 0 || at >= ROUTING_ORDER.length) return;

                        Layout.PathPreference option = ROUTING_ORDER[at];

                        // Nothing to do, and saying so would write the setup on every refresh.
                        if (this.ui.getModel().getAutoLayout().getPathPreference() == option) return;

                        this.ui.getModel().getAutoLayout().setPathPreference(option);

                        refreshRoutingLogicTooltip();

                        // Said aloud when it cannot be kept; true: a person just chose this.
                        if (!persistPathPreference(option, true))
                        {
                            this.ui.getModel().logf(java.util.logging.Level.WARNING, "autolayout.warnRoutingRuleNotStored",
                                I18n.t("autolayout.ui.pathPreference" + option.name()));
                        }
                    }
                }
            });
        });
    }

    /** Writes the routing rule into the configuration; true when stored.  `mayBuildSession` only after a click. */
    private boolean persistPathPreference(Layout.PathPreference option, boolean mayBuildSession)
    {
        try
        {
            // A refresh must not run the lazy session builder.
            AutonomySession session = mayBuildSession ? this.ui.getAutonomySession() : this.ui.autonomySession();

            return session != null && session.setGlobal("pathPreference", option.name());
        }
        catch (Exception e)
        {
            if (this.ui.getModel() != null) this.ui.getModel().log(e);

            return false;
        }
    }

    /** Carries the pre-configuration routing choice across once, if the configuration has none; `live` may be null. */
    public void migrateStoredPathPreference(Layout live)
    {
        if (live == null) return;

        final String legacy = "AutonomyPathPreference";

        String was = TrainControlUI.getPrefs().get(legacy, null);

        if (was == null) return;

        // A second call cannot tell the user's own rule from the one just written.
        if (this.pathPreferenceCarried) return;

        // The field, not getAutonomySession(): this runs from a refresh.
        AutonomySession stored = this.ui.autonomySession();

        // A legacy autonomy.json can carry a rule getGlobal cannot see.
        if (live.getPathPreference() != Layout.PathPreference.RANDOM)
        {
            TrainControlUI.getPrefs().remove(legacy);

            return;
        }

        if (stored != null && stored.getGlobal("pathPreference") != null)
        {
            // The configuration has its own answer: the old one is stale.
            TrainControlUI.getPrefs().remove(legacy);

            return;
        }

        try
        {
            Layout.PathPreference option = Layout.PathPreference.valueOf(was);

            live.setPathPreference(option);

            this.pathPreferenceCarried = true;

            // The old key goes only once the new home has it.
            if (persistPathPreference(option, false)) TrainControlUI.getPrefs().remove(legacy);
        }
        catch (Exception e)
        {
            // The key stays so it can be retried.
            if (this.ui.getModel() != null) this.ui.getModel().log(e);
        }
    }
}
