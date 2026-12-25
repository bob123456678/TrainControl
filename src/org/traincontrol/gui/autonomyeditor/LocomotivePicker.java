package org.traincontrol.gui.autonomyeditor;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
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
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import org.traincontrol.gui.util.OnMouse;
import org.traincontrol.gui.util.OnTextEdit;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;

/**
 * The one locomotive picker (OB-574): one name or several from headed groups, with Find, a none row and shortcuts.
 */
final class LocomotivePicker extends JPanel
{
    /** The most rows the list shows at once, so a long list scrolls and OK and Cancel stay on the screen. */
    private static final int MOST_ROWS = 12;

    /** The gap between the shortcut buttons (OB-188), which edge to edge read as one control. */
    private static final int SHORTCUT_GAP = 8;

    private final String prefix;
    private final boolean single;
    private final List<String> headings = new ArrayList<>();
    private final List<List<String>> groups = new ArrayList<>();
    private final Set<String> ticked = new LinkedHashSet<>();
    private final List<String[]> shortcuts = new ArrayList<>();
    private final JTextField find = new JTextField(12);
    private final JPanel list = new JPanel();
    private final JScrollPane scroll = new JScrollPane(list);
    private String prompt;
    private AbstractButton none;
    private JButton extra;
    private JButton ok;
    private JButton cancel;
    private int threeRows;
    private boolean caretInFind;
    private JDialog dialog;
    private List<String> answer;
    private String anchor;
    private JComponent afterTheList;
    private java.util.function.Consumer<Component> focus = Component::requestFocusInWindow;

    /** A picker whose parts are named `prefix.*`: one name (`single`) or any number. */
    LocomotivePicker(String prefix, boolean single)
    {
        this.prefix = prefix;
        this.single = single;
        find.setName(prefix + ".find");
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setBackground(Color.WHITE);
        list.setBorder(BorderFactory.createEmptyBorder(2, 6, 4, 6));
        scroll.setBorder(BorderFactory.createLineBorder(new Color(204, 204, 204)));
        scroll.getViewport().setBackground(Color.WHITE);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        bind(find, "DOWN", () -> move(null, 1));
    }

    /** The words above the rows. */
    LocomotivePicker prompt(String text)
    {
        prompt = text;
        return this;
    }

    /** A row above Find that means no locomotive, chosen while no other row is. */
    LocomotivePicker none(String text)
    {
        none = row(prefix + ".none", text, true);
        none.addActionListener(e -> tick(null, true));
        if (single) none.addMouseListener(OnMouse.clicked(e ->
        {
            if (e.getClickCount() == 2) answer(Collections.<String>emptyList());
        }));
        return this;
    }

    /** A group of rows, under `heading` unless it is null; a later group's heading shows only over rows. */
    LocomotivePicker group(String heading, List<String> names)
    {
        headings.add(heading);
        groups.add(new ArrayList<>(names));
        return this;
    }

    /** Each group in the order a person reads names, numbers by their value (OB-450). */
    LocomotivePicker sortedAsRead()
    {
        for (List<String> group : groups) group.sort(Util::compareAsRead);
        return this;
    }

    /** The keyboard starts in Find. */
    LocomotivePicker caretInFind()
    {
        caretInFind = true;
        return this;
    }

    /** A button that answers `name` at once, shown only where `name` is a row and no other button answers it. */
    LocomotivePicker shortcut(String label, String name)
    {
        boolean taken = false;
        for (String[] each : shortcuts) taken |= each[1].equals(name);
        if (name != null && !taken && listed(name)) shortcuts.add(new String[] {label, name});
        return this;
    }

    /** A button at the left of OK whose action, given the picker's window, answers names to add ticked. */
    LocomotivePicker extra(String name, String text, Function<Window, List<String>> action)
    {
        extra = button(name, text);
        extra.addActionListener(e -> add(action.apply(dialog)));
        return this;
    }

    /** These rows chosen; those in no group join the last. */
    LocomotivePicker chosen(Collection<String> names)
    {
        add(names);
        return this;
    }

    private boolean listed(String name)
    {
        for (List<String> group : groups) if (group.contains(name)) return true;
        return false;
    }

    /** Ticks these names, adding those in no group to the last: the extra button's answer. */
    void add(Collection<String> names)
    {
        for (String name : names) if (!listed(name)) groups.get(groups.size() - 1).add(name);
        ticked.addAll(names);
        fill();
    }

    /** Lays the picker out; `ask` does it, and a test that reads the parts without a window. */
    LocomotivePicker laidOut()
    {
        removeAll();
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(12, 14, 10, 14));
        List<JComponent> parts = new ArrayList<>();
        if (prompt != null)
        {
            JLabel words = new JLabel(prompt);
            words.setName(prefix + ".prompt");
            words.setFont(UiStyle.TEXT_FONT);
            Collections.addAll(parts, words, gap(8));
        }
        if (none != null) Collections.addAll(parts, none, gap(6), new JSeparator(), gap(6));
        JPanel findRow = findRow(find, this::fill);
        findRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, findRow.getPreferredSize().height));
        Collections.addAll(parts, findRow, gap(6), scroll);
        JPanel row = shortcutRow();
        for (String[] each : shortcuts)
        {
            JButton press = button(prefix + ".use." + each[1], each[0]);
            press.addActionListener(e -> answer(Collections.singletonList(each[1])));
            row.add(press);
            if (afterTheList == null) afterTheList = press;
        }
        if (row.getComponentCount() > 0) Collections.addAll(parts, gap(8), row);
        for (JComponent part : parts)
        {
            part.setAlignmentX(LEFT_ALIGNMENT);
            // The list alone takes the height a larger window gives
            if (part != scroll) part.setMaximumSize(new Dimension(part.getMaximumSize().width,
                part.getPreferredSize().height));
            add(part);
        }
        fill();
        return this;
    }

    /** The strip the shortcut buttons sit on, whose spacing a test measures; the first in line with the list (MT-1213). */
    static JPanel shortcutRow()
    {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, SHORTCUT_GAP, 0));
        // FlowLayout puts its gap before the first button too
        row.setBorder(BorderFactory.createEmptyBorder(0, -SHORTCUT_GAP, 0, 0));
        return row;
    }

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

    private AbstractButton row(String name, String text, boolean on)
    {
        AbstractButton out = UiStyle.plain(single ? new JRadioButton("", on) : new JCheckBox("", on));
        out.setText(text);
        out.setName(name);
        out.setFont(UiStyle.TEXT_FONT);
        out.setOpaque(false);
        out.setFocusPainted(false);
        return out;
    }

    private static JLabel heading(String text)
    {
        JLabel out = new JLabel(text);
        out.setFont(UiStyle.TEXT_FONT);
        out.setForeground(UiStyle.BLUE);
        return out;
    }

    /** A row pressed, or the none row (`name` null), which clears the rest; one name only for a single choice. */
    private void tick(String name, boolean on)
    {
        if (name == null || single) ticked.clear();
        else if (!on) ticked.remove(name);
        if (name != null && (on || single)) ticked.add(name);
        // The rows stay, and with them the keyboard (MT-1163)
        showTicks();
    }

    private void showTicks()
    {
        if (none != null) none.setSelected(ticked.isEmpty());
        for (AbstractButton row : rows()) row.setSelected(ticked.contains(nameOf(row)));
        // Gray while a single choice is out of sight, as OK would then answer nothing
        if (ok != null) ok.setEnabled(!nothingChosen() && (!single || chosenShown()));
    }

    /** The rows Find shows, in order. */
    private List<AbstractButton> rows()
    {
        List<AbstractButton> out = new ArrayList<>();
        for (Component each : list.getComponents()) if (each instanceof AbstractButton) out.add((AbstractButton) each);
        return out;
    }

    private String nameOf(Component row)
    {
        return row.getName().substring((prefix + ".train.").length());
    }

    /** The list as Find filters it, never taller than MOST_ROWS; a hidden train choice moves to the first row. */
    private void fill()
    {
        list.removeAll();
        JPanel whole = rows("");
        int count = Math.max(1, whole.getComponentCount());
        int tall = Math.min(whole.getPreferredSize().height * Math.min(count, MOST_ROWS) / count,
            java.awt.Toolkit.getDefaultToolkit().getScreenSize().height / 2);
        threeRows = Math.min(tall, whole.getPreferredSize().height * Math.min(count, 3) / count) + 4;
        for (Component row : rows(find.getText()).getComponents()) list.add(row);
        List<AbstractButton> shown = rows();
        // A choice Find hides goes to the first row shown, None first, as in a filtered list with None at its top; with
        // nothing chosen and no None, the first match once something is typed (OB-599)
        if (single && !chosenShown() && !(nothingChosen() && find.getText().trim().isEmpty()))
        {
            if (noneShown()) tick(null, true);
            else if (!shown.isEmpty()) tick(nameOf(shown.get(0)), true);
        }
        showTicks();
        scroll.setPreferredSize(new Dimension(10, tall + 4));
        list.revalidate();
        list.repaint();
        // The choice stays in sight as Find changes
        showChosen();
    }

    /** Scrolls a single choice's row into sight. */
    private void showChosen()
    {
        if (single) for (AbstractButton row : rows()) if (row.isSelected())
        {
            scroll.validate();
            list.scrollRectToVisible(row.getBounds());
        }
    }

    private JPanel rows(String typed)
    {
        JPanel out = new JPanel();
        out.setLayout(new BoxLayout(out, BoxLayout.Y_AXIS));
        out.setBorder(list.getBorder());
        for (int at = 0; at < groups.size(); at++)
        {
            if (headings.get(at) != null && (at == 0 || !groups.get(at).isEmpty()))
            {
                if (out.getComponentCount() > 0) out.add(Box.createVerticalStrut(4));
                out.add(heading(headings.get(at)));
            }
            for (String name : groups.get(at))
            {
                if (!matches(name, typed)) continue;
                AbstractButton row = row(prefix + ".train." + name, name,
                    ticked.contains(name));
                row.addActionListener(e -> press(name, row.isSelected(),
                    (e.getModifiers() & java.awt.event.ActionEvent.SHIFT_MASK) != 0));
                if (single) row.addMouseListener(OnMouse.clicked(e ->
                {
                    if (e.getClickCount() == 2) answer(Collections.singletonList(name));
                }));
                bind(row, "DOWN", () -> move(row, 1));
                bind(row, "UP", () -> move(row, -1));
                // Tab leaves the list rather than walking its rows; Space ticks the row with the keyboard
                row.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, Collections.emptySet());
                row.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, Collections.emptySet());
                bind(row, "TAB", () -> focus.accept(afterTheList == null || afterTheList.isEnabled() ? afterTheList
                    : cancel));
                bind(row, "shift TAB", () -> focus.accept(find));
                if (!single) bind(row, "ctrl A", () ->
                {
                    for (AbstractButton each : rows()) ticked.add(nameOf(each));
                    showTicks();
                });
                out.add(row);
            }
        }
        return out;
    }

    /** Find's rule: the text holds what is typed, whatever its case. */
    private static boolean matches(String text, String typed)
    {
        return text != null && text.toLowerCase(Locale.ROOT).contains(typed.trim().toLowerCase(Locale.ROOT));
    }

    /** A row pressed; with Shift, every row from the one pressed last to it, for several (the old list's range). */
    private void press(String name, boolean on, boolean shift)
    {
        List<String> shown = new ArrayList<>();
        for (AbstractButton each : rows()) shown.add(nameOf(each));
        int from = shown.indexOf(anchor);
        int to = shown.indexOf(name);
        anchor = name;
        if (single || !shift || from < 0)
        {
            tick(name, on);
            return;
        }
        for (String each : shown.subList(Math.min(from, to), Math.max(from, to) + 1))
        {
            if (on) ticked.add(each);
            else ticked.remove(each);
        }
        showTicks();
    }

    private static void bind(JComponent on, String key, Runnable run)
    {
        on.getInputMap().put(KeyStroke.getKeyStroke(key), "picker." + key);
        on.getActionMap().put("picker." + key, new AbstractAction()
        {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e)
            {
                run.run();
            }
        });
    }

    /** Up and Down from Find (`from` null) or a row: the keyboard to the next row, or back to Find above the first. */
    private void move(AbstractButton from, int by)
    {
        List<AbstractButton> shown = rows();
        int to = from == null ? 0 : shown.indexOf(from) + by;
        if (to < 0) find.requestFocusInWindow();
        if (to < 0 || to >= shown.size()) return;
        AbstractButton row = shown.get(to);
        row.requestFocusInWindow();
        row.scrollRectToVisible(new java.awt.Rectangle(row.getSize()));
        if (single) tick(nameOf(row), true);
    }

    /** The names chosen, in the rows' order; none for the none row. */
    List<String> chosen()
    {
        List<String> out = new ArrayList<>();
        for (List<String> group : groups) for (String name : group) if (ticked.contains(name)) out.add(name);
        return out;
    }

    /** OK's answer: the names chosen, or null (nothing done) for a single choice Find hides. */
    List<String> okAnswer()
    {
        return single && !chosenShown() ? null : chosen();
    }

    /** A single choice with no row chosen and no None row to stand for it: OK stays gray (OB-599). */
    private boolean nothingChosen()
    {
        return single && none == null && ticked.isEmpty();
    }

    /** Whether None's text holds what is typed in Find, as a filtered list would show it. */
    private boolean noneShown()
    {
        return none != null && matches(none.getText(), find.getText());
    }

    /** Whether a single choice is in sight: None while `noneShown`, a train while Find shows its row. */
    private boolean chosenShown()
    {
        return ticked.isEmpty() ? noneShown() : rows().stream().anyMatch(AbstractButton::isSelected);
    }

    private void answer(List<String> names)
    {
        answer = names;
        if (dialog != null) dialog.dispose();
    }

    /** In a window titled `title` over `owner`, at `where` for its size: the names chosen on OK, null on Cancel. */
    List<String> ask(Window owner, String title, Function<Dimension, Point> where, java.awt.Dialog.ModalityType blocks)
    {
        laidOut();
        fitTitle(title);
        dialog = new JDialog(owner, title, blocks);
        ApplicationLook.applyWindowIcon(dialog);
        dialog.getContentPane().add(this, BorderLayout.CENTER);
        JPanel south = buttons(dialog, prefix, () -> answer(okAnswer()), extra);
        // Tab from the list reaches the first shortcut, else the extra button, else OK, or Cancel while OK is gray
        JPanel okCancel = (JPanel) ((BorderLayout) south.getLayout()).getLayoutComponent(BorderLayout.EAST);
        ok = (JButton) okCancel.getComponent(0);
        cancel = (JButton) okCancel.getComponent(1);
        if (afterTheList == null) afterTheList = extra != null ? extra : ok;
        showTicks();
        dialog.getContentPane().add(south, BorderLayout.SOUTH);
        dialog.addWindowListener(new java.awt.event.WindowAdapter()
        {
            @Override
            public void windowOpened(java.awt.event.WindowEvent e)
            {
                if (caretInFind) find.requestFocusInWindow();
                // Not before: with no window yet, `fill` could not scroll
                showChosen();
            }
        });
        holdAtLeast(dialog, scroll.getPreferredSize().height - threeRows);
        show(dialog, where);
        dialog = null;
        return answer == null ? null : new ArrayList<>(answer);
    }

    /** Wide enough to show `title` whole beside the window's icon and close box. */
    void fitTitle(String title)
    {
        int wide = getFontMetrics(UiStyle.TEXT_FONT).stringWidth(title) + 110;
        if (getPreferredSize().width < wide) setPreferredSize(new Dimension(wide, getPreferredSize().height));
    }

    /** `ask` centered over `owner`. */
    List<String> askOver(Window owner, String title)
    {
        // Every window blocked, the main one too: a rename there while this is open would leave a stale name
        return ask(owner, title, over(owner), JDialog.ModalityType.APPLICATION_MODAL);
    }

    /** Centered over `owner`, on its screen's usable area. */
    static Function<Dimension, Point> over(Window owner)
    {
        return size ->
        {
            java.awt.GraphicsConfiguration screen = owner.getGraphicsConfiguration();
            return within(screen.getBounds(), java.awt.Toolkit.getDefaultToolkit().getScreenInsets(screen),
                new Point(owner.getX() + (owner.getWidth() - size.width) / 2,
                    owner.getY() + (owner.getHeight() - size.height) / 2), size);
        };
    }

    /** Any number of `offered`, Find over them, in a plain list over `owner`; none on Cancel (FR-325's Another...). */
    static List<String> several(Window owner, String prefix, String title, String explain, List<String> offered)
    {
        JDialog dialog = new JDialog(owner, title, JDialog.ModalityType.DOCUMENT_MODAL);
        ApplicationLook.applyWindowIcon(dialog);
        DefaultListModel<String> model = new DefaultListModel<>();
        JList<String> names = new JList<>(model);
        JTextField typed = new JTextField(12);
        names.setName(prefix + ".anotherList");
        names.setVisibleRowCount(8);
        names.setFont(UiStyle.TEXT_FONT);
        UiStyle.plain((JComponent) names.getCellRenderer());
        typed.setName(prefix + ".anotherFind");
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
            for (String name : offered) if (matches(name, typed.getText())) model.addElement(name);
            for (int i = 0; i < model.size(); i++) if (kept.contains(model.get(i))) names.addSelectionInterval(i, i);
        };
        filter.run();
        JScrollPane box = new JScrollPane(names);
        box.setBorder(BorderFactory.createLineBorder(new Color(204, 204, 204)));
        JLabel explanation = new JLabel(explain);
        explanation.setFont(UiStyle.TEXT_FONT);
        JPanel top = new JPanel(new BorderLayout(0, 6));
        top.add(explanation, BorderLayout.NORTH);
        top.add(findRow(typed, filter), BorderLayout.CENTER);
        // The list takes what the window gives or takes, so the words and Find stay whole
        JPanel body = new JPanel(new BorderLayout(0, 6));
        body.setBorder(BorderFactory.createEmptyBorder(12, 14, 10, 14));
        body.add(top, BorderLayout.NORTH);
        body.add(box, BorderLayout.CENTER);
        boolean[] ok = {false};
        dialog.getContentPane().add(body, BorderLayout.CENTER);
        dialog.getContentPane().add(buttons(dialog, prefix, () -> ok[0] = true, null), BorderLayout.SOUTH);
        holdAtLeast(dialog, names.getPreferredScrollableViewportSize().height * 5 / 8);
        show(dialog, size -> new Point(owner.getX() + 40, owner.getY() + 60));
        List<String> out = new ArrayList<>();
        if (ok[0])
        {
            keep.run();
            out.addAll(offered);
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

    /** `left` at the left, if any; OK and Cancel at the right, OK running `ok`, closing and the default. */
    private static JPanel buttons(JDialog dialog, String prefix, Runnable ok, JButton left)
    {
        JButton yes = button(prefix + ".ok", I18n.t("ui.ok"));
        JButton no = button(prefix + ".cancel", I18n.t("ui.cancel"));
        yes.addActionListener(e ->
        {
            ok.run();
            dialog.dispose();
        });
        no.addActionListener(e -> dialog.dispose());
        dialog.getRootPane().setDefaultButton(yes);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
            KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        JPanel okCancel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        okCancel.add(yes);
        okCancel.add(no);
        JPanel out = new JPanel(new BorderLayout());
        out.setBorder(BorderFactory.createEmptyBorder(0, 14, 12, 14));
        if (left != null) out.add(left, BorderLayout.WEST);
        out.add(okCancel, BorderLayout.EAST);
        return out;
    }

    /** Held at its packed size less `spare` of its list's height, so words and buttons stay whole (OB-600). */
    private static void holdAtLeast(JDialog dialog, int spare)
    {
        dialog.pack();
        dialog.setMinimumSize(new Dimension(dialog.getWidth(), dialog.getHeight() - spare));
    }

    /** Sizes, places and shows a modal window. */
    private static void show(JDialog dialog, Function<Dimension, Point> where)
    {
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.pack();
        dialog.setLocation(where.apply(dialog.getSize()));
        dialog.setVisible(true);
    }
}
