package org.traincontrol.gui.autonomyeditor;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import org.traincontrol.gui.InfoMark;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.util.I18n;
import org.traincontrol.gui.widgets.UiStyle;

/**
 * The autonomy editor's pairing of a station with its signals: the exit guard that is red while the platform is
 * claimed and the entry guard that is red when a train arrives to stay (FR-096), chosen in a window beside the
 * editor, by clicking one on the diagram, or by address (FR-136).
 */
final class EditorSignals
{
    private final AutonomyEditorPanel editor;
    /** The guard window up, and its station. */
    private JDialog guardWindow;
    private TileKey guardStation;
    /** A refused pick, said in a popup over the guard window once it is back. */
    private String refusal;

    EditorSignals(AutonomyEditorPanel editor)
    {
        this.editor = editor;
    }

    /**
     * @param guard which list
     * @param station the station's square
     * @return the signals on it
     */
    private List<GuardSignal> signalsOf(AutonomyEditorPanel.Guard guard, TileKey station)
    {
        return editor.session.getGuards(station, guard == AutonomyEditorPanel.Guard.ENTRY);
    }

    /**
     * The pairing window, for either of a station's two signal lists (FR-096) - the protecting signals, or the
     * signals guarding the way in.
     *
     * @param guard which list
     * @param station the station's square
     */
    void pairGuardSignals(AutonomyEditorPanel.Guard guard, TileKey station)
    {
        editor.signalWindowOpen = true;

        try
        {
            askAboutSignals(guard, station);
        }
        finally
        {
            // Cleared HERE, in the finally: the window has four ways out (Done, Escape, the close box, "click it on the
            // diagram"), and a flag that quietens the diagram strands the editor gray and arrowless if any one forgets.
            editor.signalWindowOpen = false;

            editor.highlightedSignals.clear();
            editor.refresh();
        }
    }

    /**
     * The list itself, with the highlight held around it by the caller.  One window that stays open, because the answer
     * is a LIST: adding, removing and looking are the same gesture repeated, and closing between each hid the list as
     * it changed.  Only "click it on the diagram" gives the window back, because the next click belongs to the diagram.
     *
     * @param station the station's square
     */
    void askAboutSignals(final AutonomyEditorPanel.Guard guard, TileKey station)
    {
        // Station Settings back first, so this hangs off it (MT-956)
        editor.stationWindows.followTheGuardPick();
        StationSettingsWindow settings = editor.stationWindows.openOn(station);
        final JDialog dialog = new JDialog(
            settings != null ? settings : editor.ownerWindow(),
            I18n.t(guard.title),
            java.awt.Dialog.ModalityType.APPLICATION_MODAL);

        TrainControlUI.applyWindowIcon(dialog);

        final DefaultListModel<String> model = new DefaultListModel<>();
        final RemovableList list = new RemovableList(model);
        final JLabel heading = new JLabel();

        final JButton byClick = UiStyle.button(new JButton(I18n.t("autosetup.ui.optionClickSignal")));
        final JButton byAddress = UiStyle.button(new JButton(I18n.t("autosetup.ui.optionSignalAddress")));
        final JButton done = UiStyle.button(new JButton(I18n.t("autosetup.ui.optionSignalsDone")));

        // How wide the heading wraps - set once the buttons are laid out, below (MT-479).
        final int[] headingWidth = {0};

        // What is paired now, on screen and on the diagram behind.  Called again after every change
        // rather than rebuilding the window.
        final Runnable show = () ->
        {
            List<GuardSignal> paired = signalsOf(guard, station);

            editor.highlightedSignals.clear();
            editor.highlightedSignals.addAll(editor.session.squaresOfAll(paired));
            editor.refresh();

            model.clear();
            list.more.clear();
            for (GuardSignal one : paired) model.addElement(describe(one, station, list));

            if (paired.isEmpty()) model.addElement(I18n.t("autosetup.ui.signalListEmpty"));

            heading.setText(AutonomyEditorPanel.wrappedAt(paired.isEmpty()
                ? I18n.f(guard.how, editor.describeTile(station))
                : I18n.f(guard.paired, editor.describeTile(station)), headingWidth[0]));

            list.setEnabled(!paired.isEmpty());

            if (!paired.isEmpty()) list.setSelectedIndex(0);
        };

        list.setVisibleRowCount(6);
        list.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);

        list.onRemove(at ->
        {
            List<GuardSignal> paired = signalsOf(guard, station);

            if (at < paired.size()) removeGuardSignal(guard, station, paired.get(at));

            show.run();
        });

        JPanel panel = new JPanel(new BorderLayout(0, 6));

        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        panel.add(heading, BorderLayout.NORTH);
        panel.add(new JScrollPane(list), BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));

        // Why some signals stay gray while picking (FR-326)
        buttons.add(InfoMark.label(I18n.t("autosetup.ui.signalNeedsAnAddress")));
        buttons.add(byClick);
        buttons.add(byAddress);
        buttons.add(done);

        panel.add(buttons, BorderLayout.SOUTH);

        // As wide as the row of buttons, up to `GUARD_WIDTH`, the sentence wrapping (MT-948); the heading keeps the
        // taller of its two sentences, so pairing the first signal changes the words and not the window (MT-479).
        String[] sentences = { I18n.f(guard.how, editor.describeTile(station)), I18n.f(guard.paired, editor.describeTile(station)) };

        headingWidth[0] = StationWindowBase.wrapWithin(Math.min(GUARD_WIDTH, buttons.getPreferredSize().width));

        int tallest = 0;

        for (String sentence : sentences)
        {
            heading.setText(AutonomyEditorPanel.wrappedAt(sentence, headingWidth[0]));

            tallest = Math.max(tallest, heading.getPreferredSize().height);
        }

        heading.setPreferredSize(new Dimension(heading.getPreferredSize().width, tallest));

        byAddress.addActionListener(e ->
        {
            pairSignalsByAddress(guard, station, dialog);

            show.run();
        });

        // The one answer that has to give the window back: the next click belongs to the diagram.  The list returns by
        // itself once the click lands (see the click handler).
        byClick.addActionListener(e ->
        {
            if (editor.needsTheGrid(station))
            {
                dialog.dispose();
                return;
            }

            // One-Way Run down first, or it would take the pick's clicks
            editor.putOneWayRunDown();
            editor.signalFor = station;
            editor.signalForGuard = guard;

            dialog.dispose();

            editor.waitFor(I18n.f(guard.click, editor.describeTile(station)));

            editor.refresh();
        });

        done.addActionListener(e -> dialog.dispose());

        // Escape closes it, which means the same as Done: every change was applied as it was made, so
        // there is nothing half-finished to discard.
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
            javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);

        dialog.getRootPane().setDefaultButton(done);

        show.run();

        dialog.setContentPane(panel);
        dialog.pack();

        // Not smaller than it packed to (OB-107): dragging the edge up would hide the buttons that finish the pairing.
        dialog.setMinimumSize(dialog.getSize());

        place(dialog, settings);
        // Over the list, which covers the gray line that says it (MT-505)
        final String why = refusal;
        refusal = null;
        if (why != null) SwingUtilities.invokeLater(() -> say(dialog, why));
        guardWindow = dialog;
        guardStation = station;
        dialog.setVisible(true);
        guardWindow = null;
    }

    /** Why the pick about to bring the guard window back was refused, said over it; null for nothing. */
    void refuseOverTheList(String refused)
    {
        refusal = refused;
    }

    /** Station Settings on this square closed: its guard window goes too. */
    void closeTheGuardWindow(TileKey square)
    {
        if (guardWindow != null && square.equals(guardStation)) guardWindow.dispose();
    }

    /** At most this wide, its sentence wrapping, unless its buttons need more (MT-948). */
    static final int GUARD_WIDTH = 420;

    /**
     * Centered over Station Settings on this station (FR-283); without one, beside the diagram rather than over its
     * middle, as its text says the signals are outlined behind it (OB-107).
     */
    private void place(Window dialog, StationSettingsWindow settings)
    {
        Window parent = editor.ownerWindow();

        if (settings != null) dialog.setLocationRelativeTo(settings);
        else if (parent == null) dialog.setLocationRelativeTo(editor.owner());
        else dialog.setLocation(AutonomyEditorPanel.besideOwner(parent.getBounds(), dialog.getSize()));
    }

    /**
     * The paired signals, each row with a red X at its right end that removes it, Remove as the X's tooltip (MT-948).
     * Grayed, as it is while it only says none is paired, it shows no X.
     */
    static final class RemovableList extends JList<String>
    {
        /** The X's room at a row's right end. */
        private static final int MARK = 26;

        private transient IntConsumer remove = at -> { };
        /** Per row, its text up to its "and N more" and every square by page, shown over those words (D376). */
        final List<String[]> more = new ArrayList<>();

        RemovableList(DefaultListModel<String> model)
        {
            super(model);

            final JLabel mark = new JLabel(org.traincontrol.gui.widgets.RowIcons.cross(14));
            final javax.swing.ListCellRenderer<? super String> plain = getCellRenderer();

            mark.setPreferredSize(new Dimension(MARK, 14));

            setCellRenderer((shown, value, index, selected, focused) ->
            {
                java.awt.Component text = plain.getListCellRendererComponent(shown, value, index, selected, focused);
                JPanel row = new JPanel(new BorderLayout());

                row.setBackground(text.getBackground());
                row.add(text, BorderLayout.CENTER);

                if (shown.isEnabled()) row.add(mark, BorderLayout.EAST);

                return row;
            });

            // A left press and release on the same row's X, the first click only: the list rebuilds at once, and a
            // double click's second click would land on the next row's X.  A hand over an X, as over a link.
            java.awt.event.MouseAdapter mouse = new java.awt.event.MouseAdapter()
            {
                private int pressed = -1;

                @Override
                public void mouseMoved(MouseEvent e)
                {
                    setCursor(crossAt(e.getPoint()) >= 0 ? org.traincontrol.gui.widgets.HandPointer.cursor() : null);
                }
                @Override
                public void mousePressed(MouseEvent e)
                {
                    pressed = SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 1 ? crossAt(e.getPoint()) : -1;
                }

                @Override
                public void mouseReleased(MouseEvent e)
                {
                    int at = pressed;

                    pressed = -1;

                    if (at >= 0 && SwingUtilities.isLeftMouseButton(e) && crossAt(e.getPoint()) == at) remove.accept(at);
                    mouseMoved(e);
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);

            // And from the keyboard, the row chosen
            javax.swing.Action removeChosen = new javax.swing.AbstractAction()
            {
                @Override
                public void actionPerformed(java.awt.event.ActionEvent e)
                {
                    if (isEnabled() && getSelectedIndex() >= 0) remove.accept(getSelectedIndex());
                }
            };

            getActionMap().put("removeChosen", removeChosen);
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "removeChosen");
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "removeChosen");

            setToolTipText("");
        }

        void onRemove(IntConsumer remove)
        {
            this.remove = remove;
        }

        /** @return the row whose X is at this point, or -1 */
        int crossAt(java.awt.Point p)
        {
            int at = isEnabled() ? locationToIndex(p) : -1;
            java.awt.Rectangle cell = at < 0 ? null : getCellBounds(at, at);

            return cell != null && cell.contains(p) && p.x >= cell.x + cell.width - MARK ? at : -1;
        }

        @Override
        public String getToolTipText(MouseEvent e)
        {
            if (crossAt(e.getPoint()) >= 0) return I18n.t("autosetup.ui.optionRemoveSignal");
            int at = locationToIndex(e.getPoint());
            String[] row = at >= 0 && at < more.size() ? more.get(at) : null;
            java.awt.Rectangle cell = row == null ? null : getCellBounds(at, at);
            return cell != null && cell.contains(e.getPoint())
                && e.getX() > cell.x + getFontMetrics(getFont()).stringWidth(row[0]) ? row[1] : null;
        }
    }

    /**
     * Adds guards by the addresses typed (FR-326), several separated by commas or spaces, a protocol after an address
     * ("88 DCC").  Any address is taken, on the diagram or not; a switch's with a warning, as it will be thrown.
     *
     * @param station the station's square
     * @param window the guard window, which its question and answer hang off
     */
    private void pairSignalsByAddress(AutonomyEditorPanel.Guard guard, TileKey station, JDialog window)
    {
        String typed = JOptionPane.showInputDialog(window, I18n.t("autosetup.ui.promptSignalAddress"), titleOf(window),
            JOptionPane.PLAIN_MESSAGE);

        if (typed == null) return;

        List<String> notNumbers = new ArrayList<>();
        List<Integer> addresses = new ArrayList<>();
        List<Accessory.accessoryDecoderType> protocols = new ArrayList<>();

        for (String piece : typed.trim().split("[,;\\s]+"))
        {
            Accessory.accessoryDecoderType protocol = Accessory.stringToAccessoryDecoderType(piece);
            // A protocol names the address before it
            if (protocol != null && !protocols.isEmpty() && protocols.get(protocols.size() - 1) == null)
            {
                protocols.set(protocols.size() - 1, protocol);
                continue;
            }
            try
            {
                if (Integer.parseInt(piece) <= 0) throw new NumberFormatException();
                addresses.add(Integer.parseInt(piece));
                protocols.add(null);
            }
            catch (NumberFormatException e)
            {
                if (!piece.isEmpty()) notNumbers.add(piece);
            }
        }

        // Said once, however many went wrong, and after the good ones have been taken: a dialog per bad address would be
        // a row of them to dismiss before seeing whether anything worked.  A signal found and refused is said too (MT-505).
        List<String> trouble = new ArrayList<>();
        if (!notNumbers.isEmpty()) trouble.add(I18n.f("autosetup.ui.errorSignalAddressNotANumber", joined(notNumbers)));
        boolean any = false;
        for (int i = 0; i < addresses.size(); i++)
        {
            GuardSignal signal = typedSignal(addresses.get(i), protocols.get(i));
            String why = addGuardSignal(guard, station, signal, false);
            any |= why == null;
            if (why != null) trouble.add(why);
            else if (editor.session.isSwitchAddress(signal, editor.parentWindow() == null ? null
                : editor.parentWindow().getModel())) trouble.add(I18n.f("autosetup.ui.warnGuardIsASwitch", label(signal)));
        }
        if (any) editor.refresh();
        if (!trouble.isEmpty()) say(window, String.join("\n", trouble));
    }

    /**
     * A typed address as a guard, at a signal on the diagram carrying it if there is one.  With no protocol typed, that
     * of the signals carrying it; MM2 where none or both do (FR-326).
     */
    private GuardSignal typedSignal(int address, Accessory.accessoryDecoderType typed)
    {
        List<GuardSignal> onTheDiagram = new ArrayList<>();
        for (Accessory.accessoryDecoderType protocol : Accessory.accessoryDecoderType.values())
        {
            if (typed != null && protocol != typed) continue;
            editor.session.squaresOf(new GuardSignal(address, protocol, null)).stream()
                .filter(square -> editor.isPairableSignal(editor.componentAt(square))).findFirst()
                .ifPresent(square -> onTheDiagram.add(new GuardSignal(address, protocol, square)));
        }
        GuardSignal chosen = new GuardSignal(address, typed, null);
        return onTheDiagram.size() == 1 ? onTheDiagram.get(0)
            : onTheDiagram.stream().filter(one -> one.protocol == chosen.protocol).findFirst().orElse(chosen);
    }

    /**
     * Adds one signal to a station's protection, and says so in words.  A refusal is RETURNED rather than said, so the
     * caller can say it where it will be seen (MT-505).
     *
     * @param station the station's square
     * @param signal the signal's square
     * @param redraw whether to repaint now - false while several are being added at once
     * @return why the signal was refused, or null when it was added
     */
    String addGuardSignal(AutonomyEditorPanel.Guard guard, TileKey station, TileKey signal, boolean redraw)
    {
        GuardSignal picked = editor.session.guardAt(signal);
        return addGuardSignal(guard, station, picked == null ? new GuardSignal(0, null, signal) : picked, redraw);
    }

    /** The same by address (FR-326), where the guard may be on no page. */
    private String addGuardSignal(AutonomyEditorPanel.Guard guard, TileKey station, GuardSignal signal, boolean redraw)
    {
        List<GuardSignal> paired = new ArrayList<>(signalsOf(guard, station));
        if (paired.stream().anyMatch(signal::sameDecoder)) return I18n.f("autosetup.ui.signalAlreadyPaired", label(signal));

        // NOT THE STATION'S OTHER GUARD (*"make sure the entry guard can never be the same as the exit guard"*).
        // The store refuses it as well; this is where the operator is told why.
        if (signalsOf(guard == AutonomyEditorPanel.Guard.ENTRY ? AutonomyEditorPanel.Guard.EXIT : AutonomyEditorPanel.Guard.ENTRY, station)
            .stream().anyMatch(signal::sameDecoder))
        {
            return I18n.f(guard == AutonomyEditorPanel.Guard.ENTRY ? "autosetup.ui.signalIsTheExitGuard"
                : "autosetup.ui.signalIsTheEntryGuard", label(signal), editor.describeTile(station));
        }

        paired.add(signal);
        editor.session.setGuards(station, guard == AutonomyEditorPanel.Guard.ENTRY, paired);
        String also = alsoGuards(signal, station);
        String name = named(signal, station);
        editor.say(editor.hint, opening(I18n.f(paired.size() == 1 ? guard.set : guard.added,
            editor.describeTile(station), name), name) + (also == null ? "" : "  " + also));
        if (redraw) editor.refresh();
        // The running layout is what throws a protecting signal.
        editor.setupChanged();
        return null;
    }

    /**
     * Takes one signal out of a station's protection, and says so in words.
     *
     * @param station the station's square
     * @param signal the signal's square
     */
    private void removeGuardSignal(AutonomyEditorPanel.Guard guard, TileKey station, GuardSignal signal)
    {
        List<GuardSignal> paired = new ArrayList<>(signalsOf(guard, station));
        if (!paired.remove(signal)) return;
        editor.session.setGuards(station, guard == AutonomyEditorPanel.Guard.ENTRY, paired);
        editor.say(editor.hint, paired.isEmpty()
            ? I18n.f(guard.cleared, editor.describeTile(station))
            : opening(I18n.f(guard.removed, named(signal, station), editor.describeTile(station)), named(signal, station)));
        editor.refresh();
        // The running layout is what throws a protecting signal.
        editor.setupChanged();
    }

    /** Which other stations a guard also guards, which it may (red while any of them is claimed); null for none. */
    private String alsoGuards(GuardSignal signal, TileKey station)
    {
        List<String> others = new ArrayList<>();
        for (TileKey other : editor.session.stationsGuardedBy(signal))
        {
            if (!other.equals(station)) others.add(editor.describeTile(other));
        }
        return others.isEmpty() ? null : I18n.f("autosetup.ui.signalAlsoGuards", label(signal), I18n.andJoined(others));
    }

    /** A square, with its page when that is not the station's own (D364). */
    private String whereIs(TileKey signal, TileKey station)
    {
        String square = editor.describeTile(signal);
        return java.util.Objects.equals(signal.getPage(), station.getPage()) ? square
            : I18n.f("autosetup.ui.signalOnPage", square, signal.getPage());
    }

    String describe(GuardSignal signal, TileKey station)
    {
        return describe(signal, station, null);
    }

    /** A guard's row by address (FR-326): its squares on the station's page, else the first that has one, then a count. */
    String describe(GuardSignal signal, TileKey station, RemovableList list)
    {
        Map<String, List<String>> pages = new java.util.LinkedHashMap<>();
        pages.put(station.getPage(), new ArrayList<>());
        List<TileKey> all = editor.session.squaresOf(signal);
        for (TileKey one : all) pages.computeIfAbsent(one.getPage(), page -> new ArrayList<>()).add(editor.describeTile(one));
        pages.values().removeIf(List::isEmpty);
        String row = I18n.f("autosetup.ui.signalListEntryOffDiagram", label(signal));
        String[] hover = null;

        if (!pages.isEmpty())
        {
            String page = pages.keySet().iterator().next();
            List<String> shown = new ArrayList<>();
            for (TileKey one : all) if (one.getPage().equals(page)) shown.add(whereIs(one, station));
            String squares = I18n.andJoined(shown);
            int more = all.size() - shown.size();
            row = more == 0 ? I18n.f("autosetup.ui.signalListEntry", label(signal), squares)
                : I18n.f("autosetup.ui.signalListEntryMore" + I18n.countForm(more), label(signal), squares, more);

            StringBuilder tip = new StringBuilder("<html>");
            pages.forEach((name, on) -> tip.append(tip.length() > 6 ? "<br>" : "").append(name).append(": ").append(I18n.andJoined(on)));
            if (more > 0) hover = new String[] {row.substring(0, row.indexOf(squares) + squares.length()), tip.toString()};
        }
        if (list != null) list.more.add(hover);
        return row;
    }

    /** A message over the guard window, under its title. */
    private static void say(JDialog window, String message)
    {
        JOptionPane.showMessageDialog(window, message, titleOf(window), JOptionPane.INFORMATION_MESSAGE);
    }

    /** The guard window's title for its popups, without its menu label's "...". */
    private static String titleOf(JDialog window)
    {
        return window.getTitle().replaceFirst("\\.\\.\\.$", "");
    }

    /** A guard as messages name it, by number as its row does: "signal 81 (at 2,2)", else its row. */
    private String named(GuardSignal signal, TileKey station)
    {
        return signal.square != null ? I18n.f("autosetup.ui.signalNamed", label(signal), whereIs(signal.square, station))
            : describe(signal, station);
    }

    /** A notice that opens with a guard's name, its first letter a capital. */
    private static String opening(String notice, String name)
    {
        return notice.startsWith(name) ? Character.toUpperCase(name.charAt(0)) + notice.substring(1) : notice;
    }

    /** A guard's address as typed, its protocol named only for DCC: "88", "88 DCC". */
    static String label(GuardSignal signal)
    {
        return signal.address <= 0 ? "?" : signal.address + Accessory.getProtocolStringForName(signal.protocol.name());
    }

    /**
     * @param signals guards
     * @return their addresses, for a menu label
     */
    String signalAddresses(List<GuardSignal> signals)
    {
        List<String> out = new ArrayList<>();
        for (GuardSignal one : signals) out.add(one.address > 0 ? label(one) : editor.addressOf(one.square));
        return joined(out);
    }

    private static String joined(List<String> pieces)
    {
        StringBuilder out = new StringBuilder();

        for (String piece : pieces)
        {
            if (out.length() > 0) out.append(", ");

            out.append(piece);
        }

        return out.toString();
    }
}
