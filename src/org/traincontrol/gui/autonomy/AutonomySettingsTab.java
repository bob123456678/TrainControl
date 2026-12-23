package org.traincontrol.gui.autonomy;

import java.awt.Dimension;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.GroupLayout;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.LayoutStyle;
import javax.swing.SwingUtilities;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.Route;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.util.Preference;
import org.traincontrol.util.I18n;

/**
 * The Auto tab's settings: loading every control from the railway, and the handler each control calls when it is let
 * go, which writes the setting or, while a run holds the setup, refuses and puts the tab back.  The controls are the
 * window's form's, handed over once in its constructor.
 */
public final class AutonomySettingsTab
{
    /** What the Autonomy settings tab asks of the main window; each member is documented where `TrainControlUI` implements it. */
    public interface Main
    {
        void applyAutoRouteListSelections();
        AutonomySession autonomySession();
        AutonomySession getAutonomySession();
        java.awt.Frame frame();
        org.traincontrol.model.ViewListener getModel();
        boolean isAutoLayoutRunning();
        void refreshActivateRoutesControls();
        void refreshRouteList();
        boolean refuseWhileARunHoldsTheSetup(java.awt.Component source);
        boolean refuseWhileARunHoldsTheSetup(java.awt.Component source, Runnable putBack);
        String whyNonAtomicRoutesAreRefused();
    }

    /** The Auto tab's settings controls, drawn by the window's form and handed over once. */
    public static final class Controls
    {
        final JComboBox<String> algorithmType;
        final JLabel jLabel2;
        final JCheckBox atomicRoutes, simulate, toggleSpecifiedRoutes, turnOffFunctionsOnArrival,
            turnOnFunctionsOnDeparture;
        final JList<Route> autoRouteList;
        final JSlider defaultLocSpeed, maxActiveTrains, maxDelay, maxLocInactiveSeconds, maximumLatency, minDelay,
            preArrivalSpeedReduction;

        public Controls(JComboBox<String> algorithmType, JLabel jLabel2, JCheckBox atomicRoutes,
            JList<Route> autoRouteList, JSlider defaultLocSpeed, JSlider maxActiveTrains, JSlider maxDelay,
            JSlider maxLocInactiveSeconds, JSlider maximumLatency, JSlider minDelay, JSlider preArrivalSpeedReduction,
            JCheckBox simulate, JCheckBox toggleSpecifiedRoutes, JCheckBox turnOffFunctionsOnArrival,
            JCheckBox turnOnFunctionsOnDeparture)
        {
            this.algorithmType = algorithmType;
            this.jLabel2 = jLabel2;
            this.atomicRoutes = atomicRoutes;
            this.autoRouteList = autoRouteList;
            this.defaultLocSpeed = defaultLocSpeed;
            this.maxActiveTrains = maxActiveTrains;
            this.maxDelay = maxDelay;
            this.maxLocInactiveSeconds = maxLocInactiveSeconds;
            this.maximumLatency = maximumLatency;
            this.minDelay = minDelay;
            this.preArrivalSpeedReduction = preArrivalSpeedReduction;
            this.simulate = simulate;
            this.toggleSpecifiedRoutes = toggleSpecifiedRoutes;
            this.turnOffFunctionsOnArrival = turnOffFunctionsOnArrival;
            this.turnOnFunctionsOnDeparture = turnOnFunctionsOnDeparture;
        }
    }

    private final Main ui;
    private final Controls controls;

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

    public AutonomySettingsTab(Main ui, Controls controls)
    {
        this.ui = ui;
        this.controls = controls;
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
                    if (!this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame(), this.ui::applyAutoRouteListSelections))
                    {
                        // Collect IDs of all selected routes
                        List<Integer> activateRouteIDs = new ArrayList<>();

                        for (Route r : this.controls.autoRouteList.getSelectedValuesList())
                            activateRouteIDs.add(r.getId());

                        // Push back into the model
                        this.ui.getModel().getAutoLayout().setActivateRouteIDs(activateRouteIDs);
                        this.ui.getModel().applyAutonomyRouteActivations();
                        this.ui.refreshRouteList();
                    }
                }
            });
    }

    /**
     * Activate Routes, let go: arms the picked routes or not as the box now says, unless a run holds the setup.  A
     * release that did not switch the box (the right button, a press dragged off) arms and disarms nothing (OB-640).
     */
    public void toggleSpecifiedRoutesMouseReleased(MouseEvent evt)
    {
        if (ControlHints.onAGreyedControl(evt)) return;

        SwingUtilities.invokeLater(() ->
            {
                Layout auto = this.ui.getModel().getAutoLayout();
                boolean ticked = this.controls.toggleSpecifiedRoutes.isSelected();

                if (!this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame()) && ticked != auto.isActivateRoutes())
                {
                    auto.setActivateRoutes(ticked);
                    this.ui.getModel().applyAutonomyRouteActivations();
                }

                this.controls.toggleSpecifiedRoutes.setSelected(auto.isActivateRoutes());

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
            JOptionPane.showMessageDialog(this.ui.frame(), e.getMessage());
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
        letGo(evt, controls.maxActiveTrains, Layout::setMaxActiveTrains);
    }

    /** The maximum latency slider, let go. */
    public void maximumLatencyMouseReleased(MouseEvent evt)
    {
        letGo(evt, () ->
        {
            this.ui.getModel().getAutoLayout().setMaxLatency(this.controls.maximumLatency.getValue());
            this.controls.maximumLatency.setValue(this.ui.getModel().getAutoLayout().getMaxLatency());
        });
    }

    /** The functions-on-departure box, let go. */
    public void turnOnFunctionsOnDepartureMouseReleased(MouseEvent evt)
    {
        letGo(evt, controls.turnOnFunctionsOnDeparture, Layout::setTurnOnFunctionsOnDeparture);
    }

    /** The functions-off-on-arrival box, let go. */
    public void turnOffFunctionsOnArrivalMouseReleased(MouseEvent evt)
    {
        letGo(evt, controls.turnOffFunctionsOnArrival, Layout::setTurnOffFunctionsOnArrival);
    }

    /**
     * The atomic routes box, let go: switching it off is refused while the railway lacks the lengths that needs.
     */
    public void atomicRoutesMouseReleased(MouseEvent evt)
    {
        letGo(evt, () ->
        {
            // Only switching OFF can be refused (while lengths are missing); going back to atomic is always safe.
            if (!this.controls.atomicRoutes.isSelected())
            {
                String why = this.ui.whyNonAtomicRoutesAreRefused();

                if (why != null)
                {
                    JOptionPane.showMessageDialog(this.ui.frame(), why);

                    // The tick goes back, as every other refusal on this panel puts it; the setting is never
                    // touched.
                    loadAutoLayoutSettings();

                    return;
                }
            }

            this.ui.getModel().getAutoLayout().setAtomicRoutes(this.controls.atomicRoutes.isSelected());
        });
    }

    /** The pre-arrival speed reduction slider, let go. */
    public void preArrivalSpeedReductionMouseReleased(MouseEvent evt)
    {
        letGo(evt, controls.preArrivalSpeedReduction, (auto, v) -> auto.setPreArrivalSpeedReduction(v / 100.0));
    }

    /** The default speed slider, let go. */
    public void defaultLocSpeedMouseReleased(MouseEvent evt)
    {
        letGo(evt, controls.defaultLocSpeed, Layout::setDefaultLocSpeed);
    }

    /** The maximum delay slider, let go. */
    public void maxDelayMouseReleased(MouseEvent evt)
    {
        letGo(evt, controls.maxDelay, Layout::setMaxDelay);
    }

    /** The inactive-minutes slider, let go. */
    public void maxLocInactiveSecondsMouseReleased(MouseEvent evt)
    {
        letGo(evt, controls.maxLocInactiveSeconds, (auto, v) -> auto.setMaxLocInactiveSeconds(v * 60));
    }

    /** The minimum delay slider, let go. */
    public void minDelayMouseReleased(MouseEvent evt)
    {
        letGo(evt, controls.minDelay, Layout::setMinDelay);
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

        this.controls.minDelay.setValue(auto.getMinDelay());
        this.controls.maxDelay.setValue(auto.getMaxDelay());
        this.controls.defaultLocSpeed.setValue(auto.getDefaultLocSpeed());
        this.controls.preArrivalSpeedReduction.setValue((int) Math.round(auto.getPreArrivalSpeedReduction() * 100));
        this.controls.maxLocInactiveSeconds.setValue(Double.valueOf(auto.getMaxLocInactiveSeconds() / 60).intValue());
        this.controls.maxActiveTrains.setValue(auto.getMaxActiveTrains());
        // Shown, never chosen: a simulation simulates (FR-267)
        this.controls.simulate.setSelected(auto.isSimulate());
        this.controls.simulate.setEnabled(false);
        this.controls.atomicRoutes.setSelected(auto.isAtomicRoutes());
        this.controls.turnOffFunctionsOnArrival.setSelected(auto.isTurnOffFunctionsOnArrival());
        this.controls.turnOnFunctionsOnDeparture.setSelected(auto.isTurnOnFunctionsOnDeparture());
        this.controls.maximumLatency.setValue(auto.getMaxLatency());

        // The routing rule, pulled from the layout like every other setting here (MT-226), so the control shows the
        // rule of the configuration that runs.
        if (this.controls.algorithmType != null)
        {
            migrateStoredPathPreference(this.ui.getModel().getAutoLayout());

            // The same restore the refusal uses: the helper holds the flag, so the listener does not run here at all.
            restoreRoutingLogicSelection();
        }        
    }

    /** Puts what the chosen routing rule does onto its control, so ten similar options can be told apart (OB-163). */
    void refreshRoutingLogicTooltip()
    {
        if (this.controls.algorithmType == null) return;

        String general = I18n.t("ui.main.tooltip.routingLogic");

        int at = this.controls.algorithmType.getSelectedIndex();

        if (at < 0 || at >= ROUTING_ORDER.length)
        {
            ControlHints.setToolTipAtRest(this.controls.algorithmType, general);

            return;
        }

        // HTML so the two paragraphs wrap.
        ControlHints.setToolTipAtRest(this.controls.algorithmType, "<html><p width=\"420\">" + general + "<br><br>"
            + I18n.t("autolayout.ui.tooltip.pathPreference" + ROUTING_ORDER[at].name())
            + "</p></html>");
    }

    /** Puts the dropdown back to the rule in force with the flag held, so the listener stays quiet. */
    public void restoreRoutingLogicSelection()
    {
        if (this.controls.algorithmType == null || this.ui.getModel() == null || !this.ui.getModel().hasAutoLayout())
            return;

        Layout.PathPreference now = this.ui.getModel().getAutoLayout().getPathPreference();

        this.restoringRoutingLogic = true;

        try
        {
            for (int at = 0; at < ROUTING_ORDER.length; at++)
            {
                if (ROUTING_ORDER[at] == now)
                {
                    this.controls.algorithmType.setSelectedIndex(at);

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
        final JComboBox<String> algorithmType = this.controls.algorithmType;

        if (algorithmType == null) return;

        // Translated at runtime: the form's English label is not ours to edit.
        if (this.controls.jLabel2 != null)
        {
            this.controls.jLabel2.setText(I18n.t("ui.main.routingLogic"));
            this.controls.jLabel2.setToolTipText(I18n.t("ui.main.tooltip.routingLogic"));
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
                    if (!this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame(), () ->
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

            return session != null && session.fold().setGlobal("pathPreference", option.name());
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

        String was = Preference.node().get(legacy, null);

        if (was == null) return;

        // A second call cannot tell the user's own rule from the one just written.
        if (this.pathPreferenceCarried) return;

        // The field, not getAutonomySession(): this runs from a refresh.
        AutonomySession stored = this.ui.autonomySession();

        // A legacy autonomy.json can carry a rule getGlobal cannot see.
        if (live.getPathPreference() != Layout.PathPreference.RANDOM)
        {
            Preference.node().remove(legacy);

            return;
        }

        if (stored != null && stored.fold().getGlobal("pathPreference") != null)
        {
            // The configuration has its own answer: the old one is stale.
            Preference.node().remove(legacy);

            return;
        }

        try
        {
            Layout.PathPreference option = Layout.PathPreference.valueOf(was);

            live.setPathPreference(option);

            this.pathPreferenceCarried = true;

            // The old key goes only once the new home has it.
            if (persistPathPreference(option, false)) Preference.node().remove(legacy);
        }
        catch (Exception e)
        {
            // The key stays so it can be retried.
            if (this.ui.getModel() != null) this.ui.getModel().log(e);
        }
    }
}
