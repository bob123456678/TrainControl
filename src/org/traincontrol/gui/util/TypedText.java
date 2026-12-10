package org.traincontrol.gui.util;

import javax.swing.JTextField;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;

/**
 * What a text box takes as the user types or pastes.
 */
public final class TypedText
{
    private TypedText()
    {
    }

    /**
     * A text field that takes only digits, typed or pasted; the route editor's number fields and cells too.
     * @param initial what it shows to start with, or null; not filtered
     * @param maxDigits the most digits it holds once an edit is applied, or 0 for no limit
     */
    public static JTextField digitsOnlyField(String initial, int columns, final int maxDigits)
    {
        JTextField field = new JTextField(initial, columns);

        ((javax.swing.text.AbstractDocument) field.getDocument()).setDocumentFilter(
            new javax.swing.text.DocumentFilter()
            {
                @Override
                public void insertString(FilterBypass fb, int offset, String text,
                    AttributeSet attr) throws BadLocationException
                {
                    if (fits(fb, 0, text)) super.insertString(fb, offset, text, attr);
                }

                @Override
                public void replace(FilterBypass fb, int offset, int length, String text,
                    AttributeSet attr) throws BadLocationException
                {
                    if (fits(fb, length, text)) super.replace(fb, offset, length, text, attr);
                }

                private boolean fits(FilterBypass fb, int replacing, String text)
                {
                    if (!digits(text)) return false;

                    if (maxDigits <= 0) return true;

                    int after = fb.getDocument().getLength() - replacing
                        + (text == null ? 0 : text.length());

                    return after <= maxDigits;
                }
            });

        return field;
    }

    private static boolean digits(String text)
    {
        return text == null || text.chars().allMatch(Character::isDigit);
    }

    private static final int MAX_TRAIN_LENGTH_DIGITS = 5;
    /** Set on the event thread while `showAsIs` writes a box, whose document then takes the text unfiltered. */
    private static volatile boolean asIs;

    /** Whether `text` is `word` or the start of it in any case, as the word is typed letter by letter. */
    private static boolean spelling(String text, String word)
    {
        return word != null && word.regionMatches(true, 0, text, 0, text.length());
    }

    /** Shows `text` as is: a length box filters only what the user types or pastes, so a stored 123456 still shows. */
    public static void showAsIs(javax.swing.text.JTextComponent box, String text)
    {
        asIs = true;
        try
        {
            box.setText(text);
        }
        finally
        {
            asIs = false;
        }
    }

    /**
     * A train length box's document: at most 5 ASCII digits, typed or pasted (a paste that would pass 5 is refused
     * whole, MT-1178), or `word`, or `rootWord` (its English), in any case, typed whole or letter by letter (both null
     * for none); nothing mixed.  Text written through `showAsIs` is taken as is.
     */
    public static javax.swing.text.PlainDocument digitsOnlyDocument(String word, String rootWord)
    {
        return new javax.swing.text.PlainDocument()
        {
            @Override
            public void insertString(int offset, String text, AttributeSet attr) throws BadLocationException
            {
                if (takes(offset, 0, text)) super.insertString(offset, text, attr);
            }

            @Override
            public void replace(int offset, int length, String text, AttributeSet attr) throws BadLocationException
            {
                if (takes(offset, length, text)) super.replace(offset, length, text, attr);
            }

            private boolean takes(int offset, int length, String text) throws BadLocationException
            {
                String now = getText(0, getLength());
                String after = now.substring(0, offset) + (text == null ? "" : text) + now.substring(offset + length);
                return asIs || (after.length() <= MAX_TRAIN_LENGTH_DIGITS && after.matches("[0-9]*"))
                    || spelling(after, word) || (rootWord != null && spelling(after, rootWord));
            }
        };
    }

    /**
     * Validates that a component's value is an integer
     */
    public static void validateInt(java.awt.event.KeyEvent evt, boolean hex)
    {
        JTextField field = (JTextField) evt.getSource();

        try
        {
            int addr = Integer.parseInt(field.getText());

            if (addr < 0)
            {
                field.setText(field.getText().replaceAll("[^0-9]", ""));
            }
        }
        catch (Exception e)
        {
            if (field.getText() != null)
            {
                String candidate = field.getText().replaceAll("[^0-9" + (hex ? "A-Fa-fx" : "") + "]", "");

                if (!candidate.equals(field.getText())) field.setText(candidate);
            }
        }
    }

    /**
     * Validates that a component's value is an integer
     */
    public static void limitLength(java.awt.event.KeyEvent evt, int maxLength)
    {
        JTextField field = (JTextField) evt.getSource();

        // Trim if needed
        if (field.getText() != null && field.getText().length() > maxLength)
        {
            field.setText(field.getText().substring(0, maxLength));
        }
    }
}
