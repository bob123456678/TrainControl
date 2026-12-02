package org.traincontrol.gui.app;

import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.Icon;
import javax.swing.InputMap;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.gui.widgets.UiStyle;
import org.traincontrol.util.I18n;

/**
 * The Log tab: the program's messages, newest first, stamped when logged, capped at {@link #MAX_CHARS}.
 *
 * A message's level (FR-190) is passed by its caller: SEVERE an error, WARNING a warning, less a notice; one logged by
 * key takes the level the key names ({@link #levelOf}), so it is the same in every language.  A gutter shows the red
 * or yellow triangle beside an error's or a warning's first line, a blank of the same width beside a notice.  The text
 * stays plain for selection, copy and Export Log.  Three boxes above the text (FR-257) hide the notices, the warnings
 * or the errors: every message stays kept, in order, and shows again when its box is ticked again.  The search box
 * at the row's right end (FR-285) hides the messages without its text, case ignored, the stamp not searched.  The cap
 * counts the hidden messages too.  {@link #log} takes any thread; the rest is event thread.
 */
public final class LogPanel extends JPanel
{
    /** About five thousand lines: inserting at the front stays cheap for the life of a session. */
    static final int MAX_CHARS = 500000;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("HH:mm:ss");
    /** The stamp and the space after it, which the search skips. */
    private static final int STAMPED = "HH:mm:ss ".length();
    final JTextArea area = new JTextArea(5, 20);
    private final JScrollPane scroll = new JScrollPane(this.area);
    final Gutter gutter = new Gutter();
    private final Icon warning;
    private final Icon error;
    /** One per message, newest first, shown or not, while its first line is kept. */
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    /** The characters the entries hold. */
    private int chars = 0;
    final JCheckBox infoBox;
    final JCheckBox warningBox;
    final JCheckBox errorBox;
    final JTextField search = new JTextField(16)
    {
        /** As tall as a type's box, so the row keeps its height. */
        @Override
        public Dimension getPreferredSize()
        {
            return new Dimension(super.getPreferredSize().width, LogPanel.this.infoBox.getPreferredSize().height);
        }
    };
    /** The search text in lower case. */
    private String needle = "";
    /** A click elsewhere in the window that left the search the keyboard (its part takes none) gives it to the log. */
    private final AWTEventListener pressAway = e ->
    {
        if (e.getID() == MouseEvent.MOUSE_RELEASED && e.getSource() != this.search && SwingUtilities.isDescendingFrom(
            (Component) e.getSource(), SwingUtilities.getWindowAncestor(this))) this.area.requestFocusInWindow();
    };

    private static final class Entry implements java.io.Serializable
    {
        private static final long serialVersionUID = 1L;
        final Level level;
        String text;
        int lines;
        /** Whether the text area holds it, as the boxes and search said when it came or last changed. */
        boolean shown;
        Entry(Level level, String text)
        {
            this.level = level;
            this.text = text;
            this.lines = count(text);
        }

        /** Keeps the first `keep` characters: the cap's cut. */
        void keep(int keep)
        {
            this.text = this.text.substring(0, keep);
            this.lines = count(this.text);
        }
        /** The lines a text spans, the last one cut short by the cap included. */
        private static int count(String text)
        {
            return text.length() - text.replace("\n", "").length() + (text.endsWith("\n") ? 0 : 1);
        }
    }

    public LogPanel()
    {
        super(new BorderLayout());
        // Read-only (MT-362): typed text would sit among the program's messages.
        this.area.setEditable(false);
        // Every other key goes past the log and its scroll pane to the trains.  Adam (OB-548): "for the log, override
        // common ones like control+A, control+C, control+V, and shift selection.  the rest can go to locomotives."
        InputMap scrolling = this.scroll.getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        for (InputMap keys : new InputMap[] {this.area.getInputMap(), scrolling})
        {
            for (KeyStroke key : keys.allKeys()) if (!kept(key)) keys.put(key, "none");
        }
        this.area.setFont(new Font("Monospaced", Font.PLAIN, 12));
        this.warning = RowIcons.warning(rowHeight() - 2, false);
        this.error = RowIcons.warning(rowHeight() - 2, true);
        this.gutter.setFocusable(false);
        ToolTipManager.sharedInstance().registerComponent(this.gutter);
        this.scroll.setRowHeaderView(this.gutter);
        setOpaque(false);
        JPanel boxes = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2));
        boxes.setOpaque(false);
        this.infoBox = box(boxes, "ui.log.showInfo", null);
        this.warningBox = box(boxes, "ui.log.showWarnings", this.warning);
        this.errorBox = box(boxes, "ui.log.showErrors", this.error);
        // The boxes' unscaled font and no margin above or below: as tall as a box, typed text whole at any scale.
        this.search.setFont(this.infoBox.getFont());
        Insets margin = this.search.getMargin();
        this.search.setMargin(new Insets(0, margin.left, 0, margin.right));
        JPanel find = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2));
        find.setOpaque(false);
        find.add(UiStyle.heading(I18n.t("ui.log.search")));
        find.add(Box.createHorizontalStrut(6));
        find.add(this.search);
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.add(boxes);
        row.add(find, BorderLayout.EAST);
        searchable();
        add(row, BorderLayout.NORTH);
        add(this.scroll, BorderLayout.CENTER);
    }

    /** The search filters as typed, takes the keyboard only when clicked, and gives it up on Escape (OB-548). */
    private void searchable()
    {
        this.search.setFocusable(false);
        this.search.getDocument().addUndoableEditListener(e -> refilter());
        this.search.addMouseListener(new MouseAdapter()
        {
            @Override
            public void mousePressed(MouseEvent e)
            {
                LogPanel.this.search.setFocusable(true);
                LogPanel.this.search.requestFocusInWindow();
            }
        });
        this.search.addFocusListener(new FocusAdapter()
        {
            @Override
            public void focusGained(FocusEvent e)
            {
                Toolkit.getDefaultToolkit().addAWTEventListener(LogPanel.this.pressAway, AWTEvent.MOUSE_EVENT_MASK);
            }
            @Override
            public void focusLost(FocusEvent e)
            {
                Toolkit.getDefaultToolkit().removeAWTEventListener(LogPanel.this.pressAway);
                if (!e.isTemporary()) LogPanel.this.search.setFocusable(false);
            }
        });
        this.search.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "clear");
        this.search.getActionMap().put("clear", new AbstractAction()
        {
            @Override
            public void actionPerformed(ActionEvent e)
            {
                LogPanel.this.search.setText("");
                LogPanel.this.area.requestFocusInWindow();
            }
        });
    }
    /** A type's show/hide box, its triangle close after; none takes the window's keys (OB-549). */
    private JCheckBox box(JPanel row, String key, Icon icon)
    {
        JCheckBox box = new JCheckBox(I18n.t(key), true);
        box.setFont(UiStyle.LABEL_FONT);
        box.setOpaque(false);
        box.setFocusable(false);
        box.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
        box.addActionListener(e -> refilter());
        if (row.getComponentCount() > 0) row.add(Box.createHorizontalStrut(16));
        row.add(box);
        if (icon != null) row.add(Box.createHorizontalStrut(3));
        if (icon != null) row.add(new JLabel(icon));
        return box;
    }

    /** Whether a message of this level is on show: an error's box, a warning's, else the notices'. */
    private boolean shows(Level level)
    {
        if (level.intValue() >= Level.SEVERE.intValue()) return this.errorBox.isSelected();
        return (level.intValue() >= Level.WARNING.intValue() ? this.warningBox : this.infoBox).isSelected();
    }

    /** Whether a message is on show: its box is ticked and it holds the search text after its stamp. */
    private boolean shows(Entry entry)
    {
        return shows(entry.level) && plain(entry.text).indexOf(this.needle, STAMPED) >= 0;
    }
    /** Text as the search compares it: lower case, a no-break space as a space. */
    private static String plain(String text)
    {
        return text.toLowerCase(Locale.ROOT).replace('\u00A0', ' ');
    }
    /** Shows the messages whose boxes are ticked and that hold the search text, in their order, and no others. */
    private void refilter()
    {
        this.needle = plain(this.search.getText());
        StringBuilder shown = new StringBuilder();
        for (Entry entry : this.entries)
        {
            entry.shown = shows(entry);
            if (entry.shown) shown.append(entry.text);
        }
        this.area.setText(shown.toString());
        this.area.setCaretPosition(0);
        this.gutter.revalidate();
        this.gutter.repaint();
    }

    /** The keys that move the caret, so select with Shift held. */
    private static final List<Integer> MOVES = Arrays.asList(KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT,
        KeyEvent.VK_RIGHT, KeyEvent.VK_KP_UP, KeyEvent.VK_KP_DOWN, KeyEvent.VK_KP_LEFT, KeyEvent.VK_KP_RIGHT,
        KeyEvent.VK_HOME, KeyEvent.VK_END, KeyEvent.VK_PAGE_UP, KeyEvent.VK_PAGE_DOWN);
    /** Whether the log keeps a key: Control+A, C or V, or Shift (Control too or not) with a key in {@link #MOVES}. */
    static boolean kept(KeyStroke key)
    {
        int held = key.getModifiers() & (InputEvent.SHIFT_DOWN_MASK | InputEvent.CTRL_DOWN_MASK
            | InputEvent.ALT_DOWN_MASK | InputEvent.META_DOWN_MASK | InputEvent.ALT_GRAPH_DOWN_MASK);
        int code = key.getKeyCode();
        if (held == InputEvent.CTRL_DOWN_MASK)
        {
            return code == KeyEvent.VK_A || code == KeyEvent.VK_C || code == KeyEvent.VK_V;
        }
        return (held & ~InputEvent.CTRL_DOWN_MASK) == InputEvent.SHIFT_DOWN_MASK && MOVES.contains(code);
    }
    /** A key's level: SEVERE when its last part starts "error" or "fatalError", WARNING when "warn", else INFO. */
    public static Level levelOf(String key)
    {
        String name = key.substring(key.lastIndexOf('.') + 1);
        if (name.startsWith("error") || name.startsWith("fatalError")) return Level.SEVERE;
        return name.startsWith("warn") ? Level.WARNING : Level.INFO;
    }

    /** Puts a message on top, stamped now rather than when the event thread gets to it (FR-051). */
    public void log(String message, Level level)
    {
        final String entry = LocalTime.now().format(STAMP) + " " + message + "\n";
        SwingUtilities.invokeLater(() ->
        {
            Entry added = new Entry(level, entry);
            added.shown = shows(added);
            this.entries.addFirst(added);
            this.chars += entry.length();
            if (added.shown)
            {
                // The newest line shows at the top, but a sideways position the reader chose stays (OB-471)
                int across = this.scroll.getHorizontalScrollBar().getValue();
                this.area.insert(entry, 0);
                this.area.setCaretPosition(0);
                // After the caret's own scroll, which is queued by the insert
                SwingUtilities.invokeLater(() -> this.scroll.getHorizontalScrollBar().setValue(across));
            }
            trim();
            this.gutter.revalidate();
            this.gutter.repaint();
        });
    }

    /** Cuts the oldest messages' text at the cap, as every insert at the front shifts it all, and forgets the empty. */
    private void trim()
    {
        Document document = this.area.getDocument();
        int excess = this.chars - MAX_CHARS;
        while (excess > 0)
        {
            Entry last = this.entries.getLast();
            int cut = Math.min(excess, last.text.length());
            // The oldest message's text ends the shown text only while it is shown
            if (last.shown)
            {
                try
                {
                    document.remove(document.getLength() - cut, cut);
                }
                catch (BadLocationException e)
                {
                    // Unreachable: both offsets come from the document itself
                }
            }
            this.chars -= cut;
            excess -= cut;
            if (cut == last.text.length()) this.entries.removeLast();
            else last.keep(last.text.length() - cut);
        }
    }

    /** The log as it shows, newest first, stamps included: plain text, as copied and exported. */
    public String text()
    {
        return this.area.getText();
    }

    /** The level marked beside a line (0 the top): its entry's on an entry's first line, else INFO. */
    Level levelAt(int line)
    {
        int start = 0;

        for (Entry entry : this.entries)
        {
            if (!entry.shown) continue;
            if (start == line) return entry.level;
            start += entry.lines;
            if (start > line) break;
        }
        return Level.INFO;
    }

    /** The triangle for a level, null for a notice. */
    Icon iconFor(Level level)
    {
        if (level.intValue() >= Level.SEVERE.intValue()) return this.error;
        return level.intValue() >= Level.WARNING.intValue() ? this.warning : null;
    }

    private int rowHeight()
    {
        return this.area.getFontMetrics(this.area.getFont()).getHeight();
    }

    /** The triangles' column, as tall as the text and scrolled with it up and down, never sideways. */
    final class Gutter extends JComponent
    {
        @Override
        public Dimension getPreferredSize()
        {
            return new Dimension(LogPanel.this.warning.getIconWidth() + 4, LogPanel.this.area.getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics g)
        {
            Rectangle clip = g.getClipBounds();
            int row = rowHeight();
            int top = LogPanel.this.area.getInsets().top;

            g.setColor(LogPanel.this.area.getBackground());
            g.fillRect(clip.x, clip.y, clip.width, clip.height);
            for (int line = Math.max(0, (clip.y - top) / row); top + line * row < clip.y + clip.height; line++)
            {
                Icon icon = iconFor(levelAt(line));
                if (icon != null) icon.paintIcon(this, g, 2, top + line * row + (row - icon.getIconHeight()) / 2);
            }
        }

        @Override
        public String getToolTipText(MouseEvent event)
        {
            Icon icon = iconFor(levelAt((event.getY() - LogPanel.this.area.getInsets().top) / rowHeight()));
            if (icon == null) return null;
            return I18n.t(icon == LogPanel.this.error ? "ui.log.markError" : "ui.log.markWarning");
        }
    }
}
