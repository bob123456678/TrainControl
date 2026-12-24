package org.traincontrol.gui.widgets;

import com.formdev.flatlaf.ui.FlatOptionPaneUI;
import com.formdev.flatlaf.util.UIScale;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GridBagConstraints;
import java.util.StringJoiner;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.UIManager;
import javax.swing.plaf.ComponentUI;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.util.I18n;

/**
 * Every popup's text wraps at {@link #CAP}, so no message, exception text or path makes a popup as wide as its longest
 * line (FR-254).  Lines that fit and the text's own line breaks are kept.  Text is shown as it is, so a name such as
 * `<html>Big` is not drawn as HTML (OB-651); a message that is HTML is passed as a component, which is left alone.
 * Swing only calls {@link #createUI}, so this is a factory, not a UI class that would hide FlatLaf's createUI.
 */
public final class WrappingOptionPaneUI
{
    /** The widest a line of a popup's text may be, in pixels at 100%; it grows with the UI scale. */
    public static final int CAP = 440;

    // Text strings
    public static final Object[] YES_NO_OPTS = {
        I18n.t("ui.yes"), // localized Yes
        I18n.t("ui.no")   // localized No
    };

    public static final Object[] OK_CANCEL_OPTS = {
        I18n.t("ui.ok"),
        I18n.t("ui.cancel")
    };

    public static ComponentUI createUI(JComponent pane)
    {
        return new FlatOptionPaneUI()
        {
            @Override
            protected void addMessageComponents(Container container, GridBagConstraints cons, Object msg, int maxll,
                boolean internallyCreated)
            {
                // The label Swing made for a line of the text
                if (internallyCreated && msg instanceof JLabel) UiStyle.plain((JLabel) msg);
                else if (msg != null && !(msg instanceof Component || msg instanceof Object[] || msg instanceof Icon))
                {
                    Font font = UIManager.getFont("OptionPane.messageFont");
                    msg = wrap(msg.toString(), optionPane.getFontMetrics(font != null ? font
                        : UIManager.getFont("Label.font")), UIScale.scale(CAP));
                    maxll = Integer.MAX_VALUE;
                }
                super.addMessageComponents(container, cons, msg, maxll, internallyCreated);
            }
        };
    }

    /** Names listed in a popup, comma-joined, each kept on one line unless it alone is wider than one. */
    public static String names(Iterable<String> names)
    {
        StringJoiner out = new StringJoiner(", ");
        for (String name : names) out.add(unbroken(name));
        return out.toString();
    }

    /** `name` with no-break spaces, which neither `wrap` nor a word-wrapping text area breaks at. */
    public static String unbroken(String name)
    {
        return name.replace(' ', '\u00A0');
    }

    /** The text broken where a line would pass `width`: at a space, after / or \ in a path, else inside the word. */
    public static String wrap(String text, FontMetrics metrics, int width)
    {
        StringJoiner out = new StringJoiner("\n");
        for (String line : text.split("\r?\n", -1))
        {
            StringBuilder wrapped = new StringBuilder();
            int start = 0;
            while (metrics.stringWidth(line.substring(start)) > width)
            {
                int end = start + 1, word = start;
                while (end < line.length() && metrics.stringWidth(line.substring(start, end + 1)) <= width) end++;
                if (end < line.length() && Character.isLowSurrogate(line.charAt(end))
                    && Character.isHighSurrogate(line.charAt(end - 1))) end += end - 1 > start ? -1 : 1;
                while (line.charAt(word) == ' ') word++;
                int cut = Math.max(line.lastIndexOf(' ', end),
                    Math.max(line.lastIndexOf('/', end - 1), line.lastIndexOf('\\', end - 1)) + 1);
                if (cut <= word) cut = end;
                if (cut >= line.length()) break;
                wrapped.append(line.substring(start, cut).replaceAll(" +$", "")).append('\n');
                for (start = cut; start < line.length() && line.charAt(start) == ' '; ) start++;
            }
            out.add(wrapped.append(line.substring(start)));
        }
        return out.toString();
    }
}
