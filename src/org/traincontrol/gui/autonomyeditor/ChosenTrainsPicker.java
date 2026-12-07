package org.traincontrol.gui.autonomyeditor;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.Window;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import org.traincontrol.gui.OnTextEdit;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.widgets.UiStyle;
import org.traincontrol.util.I18n;

/**
 * Station Settings' Information For (FR-325): ticks the locomotives the table answers for; none is General, any train.
 */
final class ChosenTrainsPicker extends JPanel
{
    /** The most rows the list shows at once, so a long list scrolls and OK and Cancel stay on the screen. */
    private static final int MOST_ROWS = 12;

    private final List<String> placed;
    private final List<String> roster;
    private final List<String> others = new ArrayList<>();
    private final Set<String> ticked = new LinkedHashSet<>();

    private final JCheckBox general = box("trainsFor.general", I18n.t("autosetup.ui.trainsForGeneral"), true);
    private final JTextField find = new JTextField(12);
    private final JPanel list = new JPanel();
    private final JScrollPane scroll = new JScrollPane(list);

    /** The trains on this layout, every locomotive, and those ticked now, which may be off the layout. */
    ChosenTrainsPicker(List<String> placed, List<String> roster, List<String> chosen)
    {
        this.placed = new ArrayList<>(placed);
        this.roster = new ArrayList<>(roster);
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(12, 14, 10, 14));
        JLabel explanation = new JLabel(AutonomyEditorPanel.wrappedAt(I18n.f("autosetup.ui.trainsForExplain",
            I18n.t("autosetup.ui.trainsForAnother")), 270));
        explanation.setFont(UiStyle.TEXT_FONT);
        general.addActionListener(e -> tick(null, true));
        find.setName("trainsFor.find");
        JPanel findRow = findRow(find, this::fill);
        findRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, findRow.getPreferredSize().height));
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setBackground(Color.WHITE);
        list.setBorder(BorderFactory.createEmptyBorder(2, 6, 4, 6));
        scroll.setBorder(BorderFactory.createLineBorder(new Color(204, 204, 204)));
        scroll.getViewport().setBackground(Color.WHITE);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        for (JComponent part : new JComponent[] {explanation, gap(8), general, gap(6), new JSeparator(), gap(6), findRow,
            gap(6), scroll})
        {
            part.setAlignmentX(LEFT_ALIGNMENT);
            add(part);
        }
        addOthers(chosen);
    }

    /** `Find` and its field, which runs `typed` on every change to the text. */
    private static JPanel findRow(JTextField field, Runnable typed)
    {
        field.getDocument().addDocumentListener(OnTextEdit.tell(typed));
        JPanel out = new JPanel(new BorderLayout(6, 0));
        out.add(UiStyle.blackLabel(I18n.t("autosetup.ui.trainsForFind")), BorderLayout.WEST);
        out.add(field, BorderLayout.CENTER);
        return out;
    }

    private static JComponent gap(int height)
    {
        return (JComponent) Box.createVerticalStrut(height);
    }

    private static JCheckBox box(String name, String text, boolean on)
    {
        JCheckBox out = new JCheckBox(text, on);
        out.setName(name);
        out.setFont(UiStyle.TEXT_FONT);
        out.setOpaque(false);
        out.setFocusPainted(false);
        return out;
    }

    private static JLabel heading(String key)
    {
        JLabel out = new JLabel(I18n.t(key));
        out.setFont(UiStyle.TEXT_FONT);
        out.setForeground(UiStyle.BLUE);
        return out;
    }

    /** A train's box pressed, or General's (`name` null): General clears the ticks, and stays ticked while none is. */
    private void tick(String name, boolean on)
    {
        if (name == null) ticked.clear();
        else if (on) ticked.add(name);
        else ticked.remove(name);
        // Only General rebuilds the list: a train's box stays, and with it the keyboard (MT-1163)
        if (name == null) fill();
        else general.setSelected(ticked.isEmpty());
    }

    /** The list as Find filters it, as tall as the whole list up to MOST_ROWS (then it scrolls) so the window never jumps. */
    private void fill()
    {
        general.setSelected(ticked.isEmpty());
        list.removeAll();
        JPanel whole = rows("");
        int count = Math.max(1, whole.getComponentCount());
        int tall = Math.min(whole.getPreferredSize().height * Math.min(count, MOST_ROWS) / count,
            java.awt.Toolkit.getDefaultToolkit().getScreenSize().height / 2);
        for (Component row : rows(find.getText()).getComponents()) list.add(row);
        scroll.setPreferredSize(new Dimension(10, tall + 4));
        scroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, tall + 4));
        list.revalidate();
        list.repaint();
    }

    private JPanel rows(String typed)
    {
        JPanel out = new JPanel();
        out.setLayout(new BoxLayout(out, BoxLayout.Y_AXIS));
        out.setBorder(list.getBorder());
        out.add(heading("autosetup.ui.trainsForPlaced"));
        rows(out, placed, typed);
        if (!others.isEmpty())
        {
            out.add(Box.createVerticalStrut(4));
            out.add(heading("autosetup.ui.trainsForOthers"));
            rows(out, others, typed);
        }
        return out;
    }

    private void rows(JPanel out, List<String> names, String typed)
    {
        for (String name : names)
        {
            if (!matches(name, typed)) continue;
            JCheckBox row = box("trainsFor.train." + name, name, ticked.contains(name));
            row.addActionListener(e -> tick(name, row.isSelected()));
            out.add(row);
        }
    }

    /** Find's rule: the name holds what is typed, whatever its case. */
    private static boolean matches(String name, String typed)
    {
        return name.toLowerCase(Locale.ROOT).contains(typed.trim().toLowerCase(Locale.ROOT));
    }

    /** What Another Locomotive... offers: the roster less the layout's trains. */
    List<String> notPlaced()
    {
        List<String> out = new ArrayList<>(roster);
        out.removeAll(placed);
        return out;
    }

    /** Ticks these trains, those not on the layout under Other locomotives: Another Locomotive...'s picks. */
    void addOthers(List<String> picked)
    {
        for (String name : picked)
        {
            if (!placed.contains(name) && !others.contains(name)) others.add(name);
        }
        ticked.addAll(picked);
        fill();
    }

    /** The trains ticked, the layout's first; empty for General. */
    List<String> chosen()
    {
        List<String> out = new ArrayList<>();
        for (String name : placed) if (ticked.contains(name)) out.add(name);
        for (String name : others) if (ticked.contains(name)) out.add(name);
        return out;
    }

    /**
     * In a window over `owner`, at `where` for its size: the trains chosen on OK (none is General), null on Cancel.
     */
    List<String> ask(Window owner, Function<Dimension, Point> where)
    {
        JDialog dialog = new JDialog(owner, I18n.t("autosetup.ui.trainsForTitle"), JDialog.ModalityType.DOCUMENT_MODAL);
        TrainControlUI.applyWindowIcon(dialog);
        boolean[] ok = {false};
        JButton another = button("trainsFor.another", I18n.t("autosetup.ui.trainsForAnother"));
        another.addActionListener(e -> addOthers(another(dialog)));
        dialog.getContentPane().add(this, BorderLayout.CENTER);
        dialog.getContentPane().add(buttons(dialog, ok, another), BorderLayout.SOUTH);
        return show(dialog, where, ok) ? chosen() : null;
    }

    /** The roster less the layout's trains, Find over it, any number picked; none on Cancel. */
    private List<String> another(Window owner)
    {
        JDialog dialog = new JDialog(owner, I18n.t("autosetup.ui.trainsForAnotherTitle"),
            JDialog.ModalityType.DOCUMENT_MODAL);
        TrainControlUI.applyWindowIcon(dialog);
        boolean[] ok = {false};
        DefaultListModel<String> model = new DefaultListModel<>();
        JList<String> names = new JList<>(model);
        JTextField typed = new JTextField(12);
        names.setName("trainsFor.anotherList");
        names.setVisibleRowCount(8);
        names.setFont(UiStyle.TEXT_FONT);
        typed.setName("trainsFor.anotherFind");
        Set<String> kept = new LinkedHashSet<>();
        Runnable keep = () ->
        {
            for (int i = 0; i < model.size(); i++) kept.remove(model.get(i));
            kept.addAll(names.getSelectedValuesList());
        };
        Runnable filter = () ->
        {
            keep.run();
            model.clear();
            for (String name : notPlaced()) if (matches(name, typed.getText())) model.addElement(name);
            for (int i = 0; i < model.size(); i++) if (kept.contains(model.get(i))) names.addSelectionInterval(i, i);
        };
        filter.run();
        JScrollPane box = new JScrollPane(names);
        box.setBorder(BorderFactory.createLineBorder(new Color(204, 204, 204)));
        JLabel explanation = new JLabel(I18n.t("autosetup.ui.trainsForAnotherExplain"));
        explanation.setFont(UiStyle.TEXT_FONT);
        JPanel body = new JPanel(new BorderLayout(0, 6));
        body.setBorder(BorderFactory.createEmptyBorder(12, 14, 10, 14));
        body.add(explanation, BorderLayout.NORTH);
        body.add(findRow(typed, filter), BorderLayout.CENTER);
        body.add(box, BorderLayout.SOUTH);
        dialog.getContentPane().add(body, BorderLayout.CENTER);
        dialog.getContentPane().add(buttons(dialog, ok, null), BorderLayout.SOUTH);
        List<String> out = new ArrayList<>();
        if (show(dialog, size -> new Point(owner.getX() + 40, owner.getY() + 60), ok))
        {
            keep.run();
            out.addAll(notPlaced());
            out.retainAll(kept);
        }
        return out;
    }

    /** `wanted` moved to keep a window of `size` inside the screen's `bounds` less its taskbar and `insets`. */
    static Point within(java.awt.Rectangle bounds, java.awt.Insets insets, Point wanted, Dimension size)
    {
        int left = bounds.x + insets.left;
        int top = bounds.y + insets.top;
        int right = bounds.x + bounds.width - insets.right;
        int bottom = bounds.y + bounds.height - insets.bottom;
        return new Point(Math.max(left, Math.min(wanted.x, right - size.width)),
            Math.max(top, Math.min(wanted.y, bottom - size.height)));
    }

    private static JButton button(String name, String text)
    {
        JButton out = UiStyle.button(new JButton(text));
        out.setName(name);
        return out;
    }

    /** `left` at the left, if any; OK and Cancel at the right, OK setting `ok` and the default. */
    private static JPanel buttons(JDialog dialog, boolean[] ok, JButton left)
    {
        JButton yes = button("trainsFor.ok", I18n.t("ui.ok"));
        JButton no = button("trainsFor.cancel", I18n.t("ui.cancel"));
        yes.addActionListener(e ->
        {
            ok[0] = true;
            dialog.dispose();
        });
        no.addActionListener(e -> dialog.dispose());
        dialog.getRootPane().setDefaultButton(yes);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
            javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        JPanel okCancel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        okCancel.add(yes);
        okCancel.add(no);
        JPanel out = new JPanel(new BorderLayout());
        out.setBorder(BorderFactory.createEmptyBorder(0, 14, 12, 14));
        if (left != null) out.add(left, BorderLayout.WEST);
        out.add(okCancel, BorderLayout.EAST);
        return out;
    }

    /** Sizes, places and shows a modal window; whether it closed by OK. */
    private static boolean show(JDialog dialog, Function<Dimension, Point> where, boolean[] ok)
    {
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.pack();
        dialog.setLocation(where.apply(dialog.getSize()));
        dialog.setVisible(true);
        return ok[0];
    }
}
