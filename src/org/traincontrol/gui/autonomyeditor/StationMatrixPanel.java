package org.traincontrol.gui.autonomyeditor;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import org.traincontrol.automation.StandingRules;
import org.traincontrol.automation.StandingRules.Answer;
import org.traincontrol.automation.StandingRules.Cell;
import org.traincontrol.automation.StandingRules.Limit;
import org.traincontrol.automation.StandingRules.Row;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.util.I18n;

/**
 * "What's allowed here" (FR-111): draws what `Layout.standingRulesAt` answered, and holds no rule itself.  A cell names a
 * side only where the sides differ; Sent Through Here is one cell, as automatic and manual trips ask it alike.
 */
final class StationMatrixPanel extends JPanel
{
    private static final Color GRAY_NO = new Color(120, 120, 120);

    private static final Font CELL_FONT = new Font("Segoe UI", Font.PLAIN, 13);

    private final JPanel table = new JPanel(new GridBagLayout());
    private final JLabel problem = new JLabel();

    /** A cell as drawn, for a test to compare with the real doors: row, tier and answer per side. */
    private final Map<String, Map<String, Answer>> drawn = new LinkedHashMap<>();

    /** The width its lines wrap at, the problem's too, and the panel's. */
    private final int lineWidth;

    /** Information for (FR-325): the trains the table answers for, cut to the room left; none is General. */
    private final JLabel chosenLine = new StationWindowBase.RoomyLabel();
    private final JPanel line = new JPanel(new BorderLayout(8, 0));
    private final JButton back;
    private List<String> chosen = new ArrayList<>();

    /** With the Information for line's pencil, which picks the trains, and its X back to General. */
    StationMatrixPanel(JButton pick, JButton back)
    {
        super(new BorderLayout(0, 6));

        this.back = back;
        JPanel heading = new JPanel();

        heading.setLayout(new BoxLayout(heading, BoxLayout.X_AXIS));
        heading.setOpaque(false);
        heading.add(UiStyle.heading(I18n.t("autosetup.ui.stationMatrixHeading")));
        heading.add(Box.createHorizontalStrut(4));
        heading.add(mark(I18n.t("autosetup.ui.stationMatrixHelp")));
        heading.setAlignmentX(LEFT_ALIGNMENT);
        // The pencil and X padded and spaced as the guard rows' (MT-1164); the X's room kept while hidden, so the pencil stays
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        JPanel room = new JPanel(new BorderLayout());
        tools.setOpaque(false);
        room.setOpaque(false);
        room.setPreferredSize(back.getPreferredSize());
        room.add(back);
        tools.add(pick);
        tools.add(Box.createHorizontalStrut(10));
        tools.add(room);
        chosenLine.setName("station.trainsFor");
        chosenLine.setFont(UiStyle.TEXT_FONT);
        chosenLine.setHorizontalAlignment(JLabel.RIGHT);
        line.setOpaque(false);
        line.add(UiStyle.blackLabel(I18n.t("autosetup.ui.stationInfoFor")), BorderLayout.WEST);
        line.add(chosenLine, BorderLayout.CENTER);
        line.add(tools, BorderLayout.EAST);
        line.setAlignmentX(LEFT_ALIGNMENT);
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, line.getPreferredSize().height));
        Box top = Box.createVerticalBox();
        top.add(heading);
        top.add(Box.createVerticalStrut(4));
        top.add(line);

        add(top, BorderLayout.NORTH);

        table.setName("station.matrix");
        table.setBackground(Color.WHITE);
        table.setBorder(BorderFactory.createLineBorder(new Color(204, 204, 204)));

        problem.setName("station.matrixProblem");
        problem.setForeground(new Color(170, 0, 0));
        problem.setFont(CELL_FONT);
        problem.setVisible(false);
        problem.setAlignmentX(LEFT_ALIGNMENT);
        // The gap under it, so it stands as far under the picture as the picture under the table
        problem.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));

        notices.setName("station.notices");
        notices.setLayout(new BoxLayout(notices, BoxLayout.Y_AXIS));
        notices.setOpaque(false);
        notices.add(problem);

        add(table, BorderLayout.CENTER);

        lineWidth = lockTheColumns();
        choose(chosen);
        // Its rows and headings blank until the railway answers, so the window opens at its size (OB-563)
        show(null, null, null);
    }

    /**
     * Why the setup stops this square, only an error (FR-226): for the window to show under the picture, in room kept for
     * four lines so the window keeps its height as it comes and goes (MT-919, MT-961).
     */
    JComponent notices()
    {
        return notices;
    }

    /** How far the notices run past the room kept for them, which the window's spare room gives up (MT-961). */
    int noticesOverflow()
    {
        return Math.max(0, notices.getLayout().preferredLayoutSize(notices).height - kept);
    }

    private final int kept = roomFor(4);

    private final JPanel notices = new JPanel()
    {
        @Override
        public Dimension getPreferredSize()
        {
            Dimension asked = super.getPreferredSize();

            asked.height = Math.max(asked.height, kept);

            return asked;
        }
    };

    /** The height of this many lines of a notice and the gap between the two. */
    private static int roomFor(int lines)
    {
        JLabel sample = new JLabel("<html>" + String.join("<br>", java.util.Collections.nCopies(lines, "X")) + "</html>");

        sample.setFont(CELL_FONT);

        return sample.getPreferredSize().height + 6;
    }

    /**
     * Sizes the table once, for the longest thing each column can say in this language and scale, so no answer moves it.
     *
     * @return the table's width
     */
    private int lockTheColumns()
    {
        Insets gap = cellGap();

        int first = UiStyle.blackLabel(I18n.t("autosetup.ui.stationMatrixTrainsCanBe")).getPreferredSize().width;

        for (String key : new String[] {"autosetup.ui.stationRowSentHere", "autosetup.ui.stationRowSentThrough",
            "autosetup.ui.stationRowSentFrom", "autosetup.ui.stationRowTurned"})
        {
            first = Math.max(first, UiStyle.blackLabel(I18n.t(key)).getPreferredSize().width);
        }

        int answers = 0;

        for (Answer each : Answer.values()) answers = Math.max(answers, line(each, verdict(each)).getPreferredSize().width);

        for (TilePorts.Side side : TilePorts.Side.values())
        {
            for (String key : new String[] {"autosetup.ui.stationSideFrom", "autosetup.ui.stationSideTo"})
            {
                answers = Math.max(answers, line(Answer.YES, I18n.f(key, sideName(side.name()))).getPreferredSize().width);
            }
        }

        int[] widths =
        {
            first + gap.left + gap.right,
            Math.max(answers, autoHeading().getPreferredSize().width) + gap.left + gap.right,
            Math.max(answers, handHeading().getPreferredSize().width) + gap.left + gap.right
        };

        ((GridBagLayout) table.getLayout()).columnWidths = widths;

        return table.getInsets().left + table.getInsets().right + widths[0] + widths[1] + widths[2];
    }

    /** Room for the lines each row may draw (`Layout.standingLinesAt`), so no answer grows the window (D367). */
    void keepRoomFor(Map<Row, Integer> lines)
    {
        int[] heights = new int[1 + Row.values().length];
        for (Map.Entry<Row, Integer> each : lines.entrySet())
        {
            heights[1 + each.getKey().ordinal()] = each.getValue() < 2 ? 0
                : each.getValue() * line(Answer.YES, "X").getPreferredSize().height + cellGap().top + cellGap().bottom;
        }
        ((GridBagLayout) table.getLayout()).rowHeights = heights;
        table.revalidate();
    }

    private static Insets cellGap()
    {
        return new Insets(5, 8, 5, 8);
    }

    private static JComponent autoHeading()
    {
        return withMark(I18n.t("autosetup.ui.stationMatrixAutomatically"), I18n.t("autosetup.ui.stationMatrixAutoHelp"));
    }

    private static JComponent handHeading()
    {
        return withMark(I18n.t("autosetup.ui.stationMatrixManually"), I18n.t("autosetup.ui.stationMatrixManualHelp")
            + "  " + I18n.t("autosetup.ui.stationMatrixHomeHelp"));
    }

    /** Shows the trains the table is to answer for: General for none, the name of one, how many of several. */
    void choose(List<String> trains)
    {
        chosen = new ArrayList<>(trains);
        chosenLine.setText(trains.isEmpty() ? I18n.t("autosetup.ui.stationInfoGeneral") : trains.size() == 1
            ? trains.get(0) : I18n.f("autosetup.ui.stationInfoTrains", trains.size()));
        chosenLine.setToolTipText(trains.isEmpty() ? null : I18n.andJoined(trains));
        back.setVisible(!trains.isEmpty());
    }

    List<String> chosen()
    {
        return new ArrayList<>(chosen);
    }

    /** The Information for line, which the pencil's window opens level with. */
    JComponent informationLine()
    {
        return line;
    }

    /** As wide as the table, whatever the lines under it hold. */
    @Override
    public Dimension getPreferredSize()
    {
        Dimension asked = super.getPreferredSize();

        asked.width = lineWidth;

        return asked;
    }

    /**
     * @param rules what the railway answered, or null with `error` to say; both null before it answers (blank cells)
     * @param error why every cell reads No, or null
     * @param stuck why a train here could not leave again, said in red where `error` is not (OB-441); or null
     */
    void show(StandingRules rules, String error, String stuck)
    {
        table.removeAll();
        drawn.clear();

        GridBagConstraints c = new GridBagConstraints();

        c.gridy = 0;
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.BOTH;
        c.insets = cellGap();

        heading(c, 0, UiStyle.blackLabel(I18n.t("autosetup.ui.stationMatrixTrainsCanBe")));
        heading(c, 1, autoHeading());
        heading(c, 2, handHeading());

        row(c, Row.SENT_HERE, "autosetup.ui.stationRowSentHere", "autosetup.ui.stationSideFrom", rules, error);
        row(c, Row.SENT_THROUGH, "autosetup.ui.stationRowSentThrough", "autosetup.ui.stationSideFrom", rules, error);
        row(c, Row.SENT_FROM, "autosetup.ui.stationRowSentFrom", "autosetup.ui.stationSideTo", rules, error);
        row(c, Row.TURNED_ROUND, "autosetup.ui.stationRowTurned", "autosetup.ui.stationSideFrom", rules, error);

        String said = error != null ? error : stuck;

        problem.setText(said == null ? "" : wrapAt(said));
        problem.setVisible(said != null);

        revalidate();
        repaint();
    }

    private String wrapAt(String text)
    {
        return TooltipText.wrappedAt(text, StationWindowBase.wrapWithin(lineWidth));
    }

    private void heading(GridBagConstraints c, int x, JComponent part)
    {
        c.gridx = x;
        c.weightx = x == 0 ? 0 : 1;

        table.add(part, c);
    }

    private void row(GridBagConstraints c, Row row, String labelKey, String sideKey, StandingRules rules, String error)
    {
        c.gridy++;
        c.gridx = 0;
        c.weightx = 0;

        JLabel label = UiStyle.blackLabel(I18n.t(labelKey));

        table.add(label, c);

        Map<String, Cell> auto = rules == null ? null : rules.cells(row, false);
        Map<String, Cell> hand = rules == null ? null : rules.cells(row, true);
        String name = I18n.t(labelKey);

        c.gridx = 1;
        c.weightx = 1;

        table.add(cell(row, "auto", I18n.f("autosetup.ui.stationCellTitle", name, I18n.t("autosetup.ui.stationMatrixAutomatically")),
            auto, sideKey, error), c);

        c.gridx = 2;

        table.add(cell(row, "hand", I18n.f("autosetup.ui.stationCellTitle", name, I18n.t("autosetup.ui.stationMatrixManually")),
            hand, sideKey, error), c);
    }

    private JComponent cell(Row row, String tier, String title, Map<String, Cell> cells, String sideKey, String error)
    {
        JPanel out = new JPanel();

        out.setLayout(new BoxLayout(out, BoxLayout.Y_AXIS));
        out.setOpaque(false);
        out.setName("station.cell." + row + "." + tier);

        Map<String, Answer> answers = new LinkedHashMap<>();

        drawn.put(row + "." + tier, answers);

        if (cells == null && error == null)
        {
            JLabel blank = line(Answer.NO, " ");

            // The answer's icon's size, so the answer only fills the line in
            blank.setIcon(new javax.swing.ImageIcon(new java.awt.image.BufferedImage(blank.getIcon().getIconWidth(),
                blank.getIcon().getIconHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB)));
            out.add(blank);

            return out;
        }

        if (cells == null || cells.isEmpty())
        {
            out.add(line(Answer.NO, I18n.t("autosetup.ui.stationAnswerNo")));

            out.setToolTipText(TooltipText.wrapped(error == null ? title : title + ": " + error));

            tipOnChildren(out);

            return out;
        }

        Set<Answer> different = new LinkedHashSet<>();

        Set<String> sentences = new LinkedHashSet<>();

        for (Map.Entry<String, Cell> each : cells.entrySet())
        {
            different.add(each.getValue().getAnswer());
            answers.put(each.getKey(), each.getValue().getAnswer());
            sentences.add(each.getValue().getWhy());
        }

        if (different.size() == 1)
        {
            Answer answer = different.iterator().next();

            out.add(line(answer, verdict(answer)));
        }
        else
        {
            // Only the sides something may happen on: the tooltip says why the rest may not
            for (Map.Entry<String, Cell> each : cells.entrySet())
            {
                if (each.getValue().getAnswer() != Answer.NO)
                {
                    out.add(line(each.getValue().getAnswer(), I18n.f(sideKey, sideName(each.getKey()))));
                }
            }
        }

        // One sentence where every side says the same, else a sentence per side
        boolean bySide = different.size() > 1 || sentences.size() > 1;

        out.setToolTipText(different.contains(Answer.SOME) ? conditions(title, cells, sideKey, bySide)
            : TooltipText.wrapped(title + ": " + String.join("  ", bySide ? sideSentences(sideKey, cells) : sentences)));

        tipOnChildren(out);

        return out;
    }

    private static List<String> sideSentences(String sideKey, Map<String, Cell> cells)
    {
        List<String> out = new ArrayList<>();

        for (Map.Entry<String, Cell> each : cells.entrySet()) out.add(sideSentence(sideKey, each));

        return out;
    }

    /** The setting each limit comes from, as Station Settings labels it. */
    private static final Map<Limit, String> LIMIT_LABELS = new EnumMap<>(Limit.class);

    static
    {
        LIMIT_LABELS.put(Limit.REVERSING, "autosetup.ui.stationTurning");
        LIMIT_LABELS.put(Limit.LENGTH, "autosetup.ui.stationMaxLength");
        LIMIT_LABELS.put(Limit.LIST, "autosetup.ui.stationWhich");
    }

    /**
     * A hover over Some trains (FR-226): why, then each condition that decides which trains, by the setting it comes
     * from.  The same for a cell of plain answers alongside.
     */
    private static String conditions(String title, Map<String, Cell> cells, String sideKey, boolean bySide)
    {
        StringBuilder html = new StringBuilder("<html><body style='width: 300px'><b>")
            .append(AutonomyEditorPanel.escape(title)).append("</b>");

        for (Map.Entry<String, Cell> each : cells.entrySet())
        {
            Cell cell = each.getValue();

            StringBuilder said = new StringBuilder();

            if (cell.getLimits().isEmpty() || cell.getAnswer() != Answer.SOME)
            {
                said.append(AutonomyEditorPanel.escape(cell.getWhy()));
            }
            else
            {
                if (cell.getReason() != null) said.append(AutonomyEditorPanel.escape(cell.getReason())).append(' ');

                said.append(AutonomyEditorPanel.escape(I18n.t("autosetup.ui.stationSomeTrains")));

                for (Map.Entry<Limit, String> limit : cell.getLimits().entrySet())
                {
                    said.append("<br>&bull; ").append(I18n.f("autosetup.ui.stationCellSide",
                        "<b>" + AutonomyEditorPanel.escape(I18n.t(LIMIT_LABELS.get(limit.getKey()))) + "</b>",
                        AutonomyEditorPanel.escape(limit.getValue())));
                }
            }

            html.append("<br>").append(!bySide || each.getKey().isEmpty() ? said : I18n.f("autosetup.ui.stationCellSide",
                "<b>" + AutonomyEditorPanel.escape(I18n.f(sideKey, sideName(each.getKey()))) + "</b>", said.toString()));

            // Every side says the same: once
            if (!bySide) break;
        }

        return html.append("</body></html>").toString();
    }

    private static String sideSentence(String sideKey, Map.Entry<String, Cell> each)
    {
        return each.getKey().isEmpty() ? each.getValue().getWhy()
            : I18n.f("autosetup.ui.stationCellSide", I18n.f(sideKey, sideName(each.getKey())), each.getValue().getWhy());
    }

    private static String sideName(String side)
    {
        return side.isEmpty() ? "" : I18n.t("autosetup.ui.side" + side);
    }

    private static String verdict(Answer answer)
    {
        switch (answer)
        {
            case YES: return I18n.t("autosetup.ui.stationAnswerYes");
            case SOME: return I18n.t("autosetup.ui.stationAnswerSome");
            default: return I18n.t("autosetup.ui.stationAnswerNo");
        }
    }

    /** A child's mouse would otherwise hide the cell's tooltip. */
    private static void tipOnChildren(JComponent out)
    {
        for (Component part : out.getComponents())
        {
            if (part instanceof JComponent) ((JComponent) part).setToolTipText(out.getToolTipText());
        }
    }

    private static JLabel line(Answer answer, String text)
    {
        JLabel label = new JLabel(text, iconOf(answer), JLabel.LEFT);

        label.setFont(CELL_FONT);
        label.setForeground(answer == Answer.NO ? GRAY_NO : Color.BLACK);

        return label;
    }

    private static JComponent withMark(String text, String help)
    {
        JPanel out = new JPanel();

        out.setLayout(new BoxLayout(out, BoxLayout.X_AXIS));
        out.setOpaque(false);
        out.add(UiStyle.blackLabel(text));
        out.add(Box.createHorizontalStrut(4));
        out.add(mark(help));

        return out;
    }

    private static JLabel mark(String help)
    {
        JLabel mark = InfoMark.label(help);

        mark.setFocusable(true);

        return mark;
    }

    /** @return what is drawn for this row and tier ("auto" or "hand"): side to answer */
    Map<String, Answer> drawnFor(Row row, String tier)
    {
        return drawn.get(row + "." + tier);
    }

    /** A tick, half a disc or a dash, drawn: these glyphs are in no font this application can count on. */
    private static Icon iconOf(Answer answer)
    {
        if (answer == Answer.YES) return RowIcons.answer(14, RowIcons.Answer.YES, new Color(31, 122, 58));
        return answer == Answer.SOME ? RowIcons.answer(14, RowIcons.Answer.SOME, new Color(154, 91, 11))
            : RowIcons.answer(14, RowIcons.Answer.NO, GRAY_NO);
    }
}
