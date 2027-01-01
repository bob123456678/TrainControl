package org.traincontrol.gui.util;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.util.function.Function;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import javax.swing.AbstractSpinnerModel;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.plaf.basic.BasicHTML;

/** The owner's label style (docs/UI-standards.md), for windows that hand-build their labels. */
public final class UiStyle
{
    /** Dark blue: section headings only. */
    public static final Color BLUE = new Color(0, 0, 155);

    /** Black: item text, such as a field's or a row's label. */
    public static final Color TEXT = Color.BLACK;

    /** Behind the row or link that has the keyboard. */
    public static final Color KEYBOARD_HERE = new Color(220, 232, 247);

    /** Segoe UI Semibold 13. */
    public static final Font LABEL_FONT = new Font("Segoe UI Semibold", Font.PLAIN, 13);

    /** Segoe UI Bold 12: every button. */
    public static final Font BUTTON_FONT = new Font("Segoe UI", Font.BOLD, 12);

    public static final Font TEXT_FONT = new Font("Segoe UI", Font.PLAIN, 14);

    private UiStyle()
    {
    }

    /** Has a component show its text as it is, so a name such as `<html>Big` is not drawn as HTML (OB-651). */
    public static <T extends JComponent> T plain(T c)
    {
        c.putClientProperty("html.disable", Boolean.TRUE);
        c.putClientProperty(BasicHTML.propertyKey, null);
        return c;
    }

    /** A label's text without the colon some older bundle entries end in. */
    public static String withoutColon(String text)
    {
        String t = text.trim();
        return t.endsWith(":") ? t.substring(0, t.length() - 1).trim() : t;
    }

    /** A field or row label: item text, black. */
    public static JLabel label(String text)
    {
        JLabel l = new JLabel(text);
        style(l);
        return l;
    }

    /** A label in black, as the standard has it, for a window whose section headings alone are blue. */
    public static JLabel blackLabel(String text)
    {
        JLabel l = new JLabel(text);
        l.setFont(LABEL_FONT);
        l.setForeground(Color.BLACK);
        return l;
    }

    /** A section heading: dark blue. */
    public static JLabel heading(String text)
    {
        JLabel l = new JLabel(text);
        styleHeading(l);
        return l;
    }

    /** Puts a button in the standard's button font, and returns it. */
    public static <T extends javax.swing.AbstractButton> T button(T b)
    {
        b.setFont(BUTTON_FONT);
        return b;
    }

    /** A menu item that does this when it is chosen; the caller adds it to its menu. */
    public static JMenuItem item(String text, Runnable does)
    {
        JMenuItem item = new JMenuItem(text);
        item.addActionListener(e -> does.run());
        return item;
    }

    /** Puts a label in the item style. */
    public static void style(JLabel l)
    {
        l.setFont(LABEL_FONT);
        l.setForeground(TEXT);
    }

    /** Puts a label in the section heading style. */
    public static void styleHeading(JLabel l)
    {
        l.setFont(LABEL_FONT);
        l.setForeground(BLUE);
    }

    /** A color moved part of the way towards another: howFar 0 is `from` unchanged, 1 is `towards`. */
    public static Color blend(Color from, Color towards, double howFar)
    {
        return new Color(
            (int) Math.round(from.getRed() + (towards.getRed() - from.getRed()) * howFar),
            (int) Math.round(from.getGreen() + (towards.getGreen() - from.getGreen()) * howFar),
            (int) Math.round(from.getBlue() + (towards.getBlue() - from.getBlue()) * howFar));
    }

    /**
     * Arrows for a plain text box, which keeps what is typed as typed; the caller makes the box its editor.  An arrow,
     * or the Up or Down key, writes `shown` of where `step` (1 or -1) goes, and stays for null; `value` is the box's.
     */
    public static JSpinner arrows(JTextField box, Supplier<Object> value, IntFunction<Object> step,
        Function<Object, String> shown)
    {
        return new JSpinner(new AbstractSpinnerModel()
        {
            @Override
            public Object getValue()
            {
                return value.get();
            }
            @Override
            public Object getNextValue()
            {
                return step.apply(1);
            }
            @Override
            public Object getPreviousValue()
            {
                return step.apply(-1);
            }
            @Override
            public void setValue(Object to)
            {
                box.setText(shown.apply(to));
                fireStateChanged();
            }
        });
    }

    /**
     * The width the widest heading, check box, radio or button under these needs, shown or hidden, so the column does
     * not jump when one appears.  A dropdown's phrases and a wrapped sentence take the column's width; they do not set
     * it.
     */
    public static int widestText(Component... roots)
    {
        int widest = 0;

        for (Component c : roots)
        {
            if (c == null || c instanceof JComboBox) continue;

            String text = c instanceof AbstractButton ? ((AbstractButton) c).getText()
                : c instanceof JLabel ? ((JLabel) c).getText() : null;

            if (text != null)
            {
                if (!text.startsWith("<html>")) widest = Math.max(widest, c.getMinimumSize().width);
            }
            else if (c instanceof Container)
            {
                widest = Math.max(widest, widestText(((Container) c).getComponents()));
            }
        }

        return widest;
    }
}
