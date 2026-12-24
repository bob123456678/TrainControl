package org.traincontrol.gui.locomotive;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextField;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.util.OnMouse;
import org.traincontrol.gui.util.OnTextEdit;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.util.I18n;

/**
 * The locomotives of one multi-unit as a list: a tick, a speed multiplier and a Reverse tick for each, with a filter.
 * The Multi-Unit tab of the Locomotive Settings window shows it.  A multi-unit the
 * Central Station defines is shown, not edited.
 */
final class MultiUnitPanel extends JPanel
{
    private static final Integer MAX_MU_SELECTOR_LOC_NAME_LENGTH = 16;

    private final boolean readOnly;
    private final JPanel scrollPanel = new JPanel(new GridBagLayout());
    private final JPanel headingPanel = new JPanel(new GridBagLayout());
    private final JPanel top = new JPanel(new BorderLayout(6, 0));
    private final JLabel filterLabel = UiStyle.label(UiStyle.withoutColon(I18n.t("loc.ui.filterList")));
    private final JTextField filterField = new JTextField();
    /** Each row and its locomotive, whose name is read when it is needed: a Sync or an import can change it (OB-645). */
    private final Map<JPanel, Locomotive> rows = new LinkedHashMap<>();
    // False for a locomotive deleted since the list was built, whose name another may have now
    private final Predicate<Locomotive> stillThere;
    private final JScrollPane scrollPane = new JScrollPane(scrollPanel);
    private final Runnable onChange;
    private final int reverseWidth;
    private Map<Locomotive, Double> loaded;

    /** @param onChange told whenever a tick or a number changes, or null */
    MultiUnitPanel(LocomotiveSettingsWindow.Main ui, Locomotive l, Runnable onChange)
    {
        super(new GridBagLayout());

        this.onChange = onChange;

        // If the multi unit is defined in the central station, enter a read-only mode
        this.readOnly = l.getDecoderType() == Locomotive.decoderType.MULTI_UNIT;
        this.stillThere = loco -> readOnly || ui.getModel().getLocByName(loco.getName()) == loco;

        List<Locomotive> allLocomotives = new ArrayList<>(
            !readOnly ? ui.getModel().getLocomotives() : l.getModelMultiUnitLocomotives());
        Map<String, Double> currentLinkedLocos = !readOnly ? l.getLinkedLocomotiveNames() : l.getModelMultiUnitLocomotiveNames();
        List<Locomotive> here = ui.getModel().getLocomotives();
        // The station's map is keyed by the station's names, the head's own links by names here
        Function<Locomotive, String> keyOf = loco -> readOnly ? loco.stationMemberKeyIn(currentLinkedLocos, here)
            : currentLinkedLocos.containsKey(loco.getName()) ? loco.getName() : null;

        // Sort allLocomotives to prioritize currentLinkedLocos and then alphabetically by name
        Collections.sort(allLocomotives, (a, b) ->
        {
            boolean aLinked = keyOf.apply(a) != null;
            boolean bLinked = keyOf.apply(b) != null;

            if (aLinked && !bLinked) return -1;
            else if (!aLinked && bLinked) return 1;
            else return a.getName().compareToIgnoreCase(b.getName());
        });

        setFont(new Font("Segoe UI", Font.PLAIN, 12));

        filterField.setToolTipText(I18n.t("loc.ui.tooltip.filterByLocomotiveName"));
        filterField.setName("multi.filter");

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 4, 5, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 1;

        top.setOpaque(false);
        top.add(filterLabel, BorderLayout.WEST);
        top.add(filterField, BorderLayout.CENTER);
        add(top, gbc);

        JLabel nameLabel = UiStyle.label(I18n.t("loc.ui.labelLocomotiveName"));

        JLabel multiplierLabel = UiStyle.label(I18n.t("loc.ui.labelSpeedMultiplierPercent"));
        multiplierLabel.setToolTipText(I18n.t("loc.ui.tooltip.adjustRelativeSpeed"));

        JLabel reverseLabel = UiStyle.label(I18n.t("loc.ui.labelReverse"));
        reverseLabel.setToolTipText(I18n.t("loc.ui.tooltip.swapDirection"));

        // A check box paints its box inside its own left inset: the headings over the two box columns start there too
        int box = new JCheckBox().getInsets().left;

        nameLabel.setBorder(BorderFactory.createEmptyBorder(0, box, 0, 0));
        reverseLabel.setBorder(BorderFactory.createEmptyBorder(0, box, 0, 0));

        // Reverse is as wide as its heading, in every row, so the heading starts at the boxes and the window's least width
        // counts no empty room beside them
        reverseWidth = reverseLabel.getPreferredSize().width + com.formdev.flatlaf.util.UIScale.scale(6);

        headingPanel.setOpaque(false);
        columns(headingPanel, nameLabel, multiplierLabel, null, reverseLabel);

        for (Locomotive loco : allLocomotives)
        {
            if (readOnly || // show all the CS MU's locomotives for informational purposes
                l.canBeLinkedTo(loco, false) || l.isLinkedTo(loco))
            {
                rows.put(buildRow(loco, keyOf.apply(loco), currentLinkedLocos), loco);
            }
        }

        filterField.getDocument().addDocumentListener(OnTextEdit.tell(this::render));

        render();

        // sanity check - should never happen unless CS data is corrupt
        if (readOnly)
        {
            filterField.setVisible(false);
            filterLabel.setVisible(false);
        }

        scrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        // Make scrolling faster
        scrollPane.getVerticalScrollBar().setUnitIncrement(scrollPane.getVerticalScrollBar().getUnitIncrement() * 16);

        gbc.gridy = 1;
        gbc.weighty = 1;
        gbc.fill = GridBagConstraints.BOTH;
        add(scrollPane, gbc);

        this.loaded = ticked();
    }

    /** Says what the list is for, as an (i) at the end of the filter's row. */
    void setNote(String note)
    {
        top.add(InfoMark.label(note), BorderLayout.EAST);
    }

    /** How many pixels wider the list must be to show every column beside its scroll bar (negative: to spare). */
    int shortfall()
    {
        Insets around = scrollPane.getInsets();

        return scrollPanel.getPreferredSize().width + scrollPane.getVerticalScrollBar().getPreferredSize().width
            - (scrollPane.getWidth() - around.left - around.right);
    }

    /**
     * Lays out a heading or a row in the same four columns: name, slider, its value, Reverse.  A null `value` lets the
     * slider's column take the value's room.
     */
    private void columns(JPanel panel, Component name, Component slider,
        Component value, Component reverse)
    {
        GridBagConstraints c = new GridBagConstraints();

        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(0, 0, 0, 10);
        c.weightx = 0;
        name.setPreferredSize(new Dimension(com.formdev.flatlaf.util.UIScale.scale(170), name.getPreferredSize().height));
        panel.add(name, c);

        c.gridx = 1;
        c.weightx = 1;
        c.gridwidth = value == null ? 2 : 1;
        panel.add(slider, c);

        c.gridx = 3;
        c.gridwidth = 1;
        c.weightx = 0;
        c.insets = new Insets(0, 0, 0, 0);
        reverse.setPreferredSize(new Dimension(reverseWidth, reverse.getPreferredSize().height));
        panel.add(reverse, c);

        // Added last, so a row's first three components stay the name, the slider and Reverse
        if (value != null)
        {
            c.gridx = 2;
            c.gridwidth = 1;
            c.weightx = 0;
            c.insets = new Insets(0, 0, 0, 10);
            panel.add(value, c);
        }
    }

    /** @param key the key of `currentLinkedLocos` this row's locomotive is under, or null */
    private JPanel buildRow(Locomotive loco, String key, Map<String, Double> currentLinkedLocos)
    {
        JPanel rowPanel = new JPanel(new GridBagLayout());

        rowPanel.setOpaque(false);

        JCheckBox checkBox = new JCheckBox("", key != null);

        name(checkBox, loco);
        checkBox.setFocusable(false);

        double multiplierValue = key == null ? 1.0 : currentLinkedLocos.get(key);
        boolean isReversed = multiplierValue < 0;

        // Rounded: 0.57 * 100 is 56.99..., which a cast would show, and the next Save write, as 56
        JSlider multiplierSlider = new JSlider(0, 200, (int) Math.round(Math.abs(multiplierValue) * 100));
        multiplierSlider.setMajorTickSpacing(50);
        multiplierSlider.setMinorTickSpacing(50);
        multiplierSlider.setPaintTicks(true);
        multiplierSlider.setPaintLabels(false);
        multiplierSlider.setSnapToTicks(false);
        multiplierSlider.setPreferredSize(new Dimension(com.formdev.flatlaf.util.UIScale.scale(150),
            multiplierSlider.getPreferredSize().height));
        multiplierSlider.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        multiplierSlider.setFocusable(true);

        // The value is read beside the slider, which carries ticks only
        JLabel valueLabel = new JLabel(multiplierSlider.getValue() + "%", JLabel.RIGHT);

        valueLabel.setPreferredSize(new Dimension(com.formdev.flatlaf.util.UIScale.scale(44),
            valueLabel.getPreferredSize().height));

        // Update tooltip to show selected value on hover
        multiplierSlider.addMouseMotionListener(new MouseMotionAdapter()
        {
            @Override
            public void mouseMoved(MouseEvent e)
            {
                JSlider source = (JSlider) e.getSource();
                source.setToolTipText(String.valueOf(source.getValue()) + "%");
            }
        });

        // Add change listener to jump to 1 if the value is 0
        multiplierSlider.addChangeListener(e ->
        {
            if (multiplierSlider.getValue() == 0) multiplierSlider.setValue(1);

            valueLabel.setText(multiplierSlider.getValue() + "%");
            changed();
        });

        // Add mouse listener to reset to 100 on double-click
        multiplierSlider.addMouseListener(OnMouse.clicked(e ->
        {
            if (e.getClickCount() == 2) multiplierSlider.setValue(100);
        }));

        JCheckBox reverseCheckBox = new JCheckBox("", isReversed);
        reverseCheckBox.setFocusable(false);

        checkBox.addActionListener(e -> changed());
        reverseCheckBox.addActionListener(e -> changed());

        // Central station multi units are read-only
        if (readOnly)
        {
            checkBox.setSelected(true);
            checkBox.setEnabled(false);
            reverseCheckBox.setEnabled(false);
            multiplierSlider.setEnabled(false);
        }

        columns(rowPanel, checkBox, multiplierSlider, valueLabel, reverseCheckBox);

        return rowPanel;
    }

    private static void name(JCheckBox checkBox, Locomotive loco)
    {
        String name = loco.getName();

        UiStyle.plain(checkBox).setText(name.length() > MAX_MU_SELECTOR_LOC_NAME_LENGTH
            ? name.substring(0, MAX_MU_SELECTOR_LOC_NAME_LENGTH) + "..." : name);
        checkBox.setToolTipText(name);
    }

    /** Shows every locomotive under the name it has now, and none deleted since; the ticks and numbers stay. */
    void refreshNames()
    {
        boolean renamed = false;

        for (Map.Entry<JPanel, Locomotive> row : rows.entrySet())
        {
            JCheckBox checkBox = (JCheckBox) row.getKey().getComponent(0);

            renamed |= !row.getValue().getName().equals(checkBox.getToolTipText());
            name(checkBox, row.getValue());
            row.getKey().setVisible(stillThere.test(row.getValue()));
        }

        // The filter searches the names
        if (renamed) render();
    }

    private void changed()
    {
        if (onChange != null) onChange.run();
    }

    /** Lays out the heading and the rows that match the filter, or says none do. */
    private void render()
    {
        String text = filterField.getText().toLowerCase(Locale.ROOT);

        scrollPanel.removeAll();

        GridBagConstraints scrollGbc = new GridBagConstraints();
        scrollGbc.insets = new Insets(2, 4, 2, 4);
        scrollGbc.fill = GridBagConstraints.HORIZONTAL;
        scrollGbc.weightx = 1;
        scrollGbc.gridwidth = 3;

        scrollPanel.add(headingPanel, scrollGbc);
        scrollGbc.gridy++;
        scrollPanel.add(Box.createVerticalStrut(2), scrollGbc);

        boolean hasRows = false;

        for (Map.Entry<JPanel, Locomotive> row : rows.entrySet())
        {
            // The whole name, which the row may show cut
            if (row.getValue().getName().toLowerCase(Locale.ROOT).contains(text))
            {
                scrollGbc.gridy++;
                scrollPanel.add(row.getKey(), scrollGbc);
                hasRows = true;
            }
        }

        headingPanel.setVisible(hasRows);

        if (!hasRows)
        {
            scrollGbc.gridy++;
            scrollPanel.add(new JLabel(I18n.t("loc.ui.labelNoLocomotivesFound")), scrollGbc);
        }

        // Pushes the rows to the top when there are few
        scrollGbc.gridy++;
        scrollGbc.weighty = 1;
        scrollPanel.add(Box.createGlue(), scrollGbc);

        scrollPanel.revalidate();
        scrollPanel.repaint();
    }

    /** Whether the list is the Central Station's, shown and not edited. */
    boolean isReadOnly()
    {
        return readOnly;
    }

    /** The names now of the locomotives ticked, each with its multiplier (negative when Reverse is ticked). */
    Map<String, Double> chosen()
    {
        Map<String, Double> out = new HashMap<>();

        ticked().forEach((loco, multiplier) -> out.put(loco.getName(), multiplier));

        return out;
    }

    /** Read from every row, not only the ones the filter shows. */
    private Map<Locomotive, Double> ticked()
    {
        Map<Locomotive, Double> out = new HashMap<>();

        for (Map.Entry<JPanel, Locomotive> row : rows.entrySet())
        {
            JPanel rowPanel = row.getKey();
            JCheckBox checkBox = (JCheckBox) rowPanel.getComponent(0);
            JSlider multiplierSlider = (JSlider) rowPanel.getComponent(1);
            JCheckBox reverseCheckBox = (JCheckBox) rowPanel.getComponent(2);

            if (checkBox.isSelected() && stillThere.test(row.getValue()))
            {
                double multiplier = multiplierSlider.getValue() / 100.0;

                if (reverseCheckBox.isSelected()) multiplier = -multiplier;

                if (multiplier != 0 && multiplier >= -2 && multiplier <= 2)
                {
                    out.put(row.getValue(), multiplier);
                }
            }
        }

        return out;
    }

    /** Whether the list differs from what it showed when it was built, a member deleted since aside. */
    boolean isDirty()
    {
        Map<Locomotive, Double> before = new HashMap<>(loaded);

        before.keySet().removeIf(stillThere.negate());

        return !readOnly && !ticked().equals(before);
    }
}
